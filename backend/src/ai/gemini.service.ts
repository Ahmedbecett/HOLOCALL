import { Injectable, Logger } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';

/**
 * Structured appearance profile — mirrors AvatarCustomization on the client
 * (android/.../ApiModels.kt) and Avatar.customization (JSONB) in the DB.
 * Values are whitelist-locked to the exact presets the Android UI renders.
 */
export interface GeminiAppearanceProfile {
  outfit?: {
    style?: string;
    primaryColor?: string;
    secondaryColor?: string;
    shoes?: string;
    accessory?: string;
  };
  appearance?: {
    hairStyle?: string;
    hairColor?: string;
    eyeColor?: string;
    skinTone?: string;
    bodyBuild?: string;
  };
  pose?: {
    style?: string;
  };
  background?: {
    scene?: string;
  };
}

const OUTFIT_STYLES = ['CASUAL', 'FORMAL', 'SPORT', 'TRADITIONAL', 'TECHWEAR'];
const SHOES = ['SNEAKERS', 'SHOES', 'BOOTS', 'SANDALS'];
const ACCESSORIES = ['NONE', 'GLASSES', 'HAT', 'HEADPHONES'];
const HAIR_STYLES = ['SHORT', 'MEDIUM', 'LONG', 'CURLY', 'BALD'];
const BODY_BUILDS = ['BUILD_SLIM', 'BUILD_AVERAGE', 'BUILD_ATHLETIC'];
const POSES = ['RELAXED', 'CONFIDENT', 'FRIENDLY', 'ATTENTIVE', 'CELEBRATION'];
const SCENES = ['STUDIO', 'GRADIENT', 'OFFICE', 'OUTDOOR', 'NEBULA', 'SUNSET'];

const ENUM_MAPS: Record<string, string[]> = {
  'outfit.style': OUTFIT_STYLES,
  'outfit.shoes': SHOES,
  'outfit.accessory': ACCESSORIES,
  'appearance.hairStyle': HAIR_STYLES,
  'appearance.bodyBuild': BODY_BUILDS,
  'pose.style': POSES,
  'background.scene': SCENES,
};

const HEX_RE = /^#[0-9a-fA-F]{3,8}$/;
const MAX_STRING_FIELDS: Record<string, number> = {
  'appearance.hairColor': 9,
  'appearance.eyeColor': 9,
  'appearance.skinTone': 20,
};

const PHOTO_ANALYSIS_PROMPT = `You are the appearance analyzer for HOLOCALL, a 3D hologram calling app.
The photos show ONE consenting user creating their own digital avatar.
Analyze their real appearance and reply with ONLY a JSON object (no markdown, no commentary) describing how their digital human should look, using EXACTLY this shape and these allowed values:

{
  "outfit": {"style": one of ${JSON.stringify(OUTFIT_STYLES)}, "primaryColor": "#hex of dominant clothing color", "secondaryColor": "#hex", "shoes": one of ${JSON.stringify(SHOES)} or null, "accessory": one of ${JSON.stringify(ACCESSORIES)}},
  "appearance": {"hairStyle": one of ${JSON.stringify(HAIR_STYLES)}, "hairColor": "#hex", "eyeColor": "#hex or null", "skinTone": "TONE_01".."TONE_06" (lightest to deepest), "bodyBuild": one of ${JSON.stringify(BODY_BUILDS)}},
  "pose": {"style": one of ${JSON.stringify(POSES)}},
  "background": {"scene": one of ${JSON.stringify(SCENES)}}
}

Rules:
- Derive colors from the photos (clothing, hair, eyes, skin). Hair/eye colors as #hex.
- If a photo shows no shoes or they are not visible, set shoes to null.
- If the person wears glasses, accessory is "GLASSES".
- Choose the closest allowed preset for every enum field; never invent values.
- If the photos are unusable for this purpose (no clear human face, not a single person, low quality, multiple different people), reply with ONLY: {"error": "<short English reason>"}`;

const DESCRIPTION_PROMPT = `You convert a person's self-description into the appearance configuration of their 3D avatar for HOLOCALL.
Reply with ONLY a JSON object (no markdown) in this exact shape, choosing ONLY from the allowed values:

{
  "outfit": {"style": one of ${JSON.stringify(OUTFIT_STYLES)}, "primaryColor": "#hex or null", "secondaryColor": "#hex or null", "shoes": one of ${JSON.stringify(SHOES)} or null, "accessory": one of ${JSON.stringify(ACCESSORIES)} or null},
  "appearance": {"hairStyle": one of ${JSON.stringify(HAIR_STYLES)}, "hairColor": "#hex or null", "eyeColor": "#hex or null", "skinTone": null, "bodyBuild": one of ${JSON.stringify(BODY_BUILDS)} or null},
  "pose": {"style": one of ${JSON.stringify(POSES)}},
  "background": {"scene": one of ${JSON.stringify(SCENES)}}
}

Rules:
- Map the user's words to the closest allowed preset (any language: Arabic, French, English, ...).
- Only include fields the description actually implies; omit others (null).
- Colors mentioned in words become #hex.
- Never invent values outside the lists.`;

/**
 * Gemini integration for HOLOCALL (free tier friendly).
 *
 * Design guarantees:
 *  - Zero new npm dependencies: uses Node 22's global fetch against the
 *    Gemini REST API (generativelanguage.googleapis.com).
 *  - Every failure path resolves to `null` and logs a warning — the avatar
 *    pipeline and the customization UI keep working without AI. The app is
 *    never blocked by Gemini being down, slow, or unconfigured.
 *  - All values are whitelist-locked before they reach the database, so the
 *    model can never inject arbitrary strings into the client UI presets.
 */
@Injectable()
export class GeminiService {
  private readonly logger = new Logger(GeminiService.name);
  private readonly apiKey: string | undefined;
  private readonly model: string;
  /** Tried in order when the primary model is not available for this key. */
  private readonly fallbackModels: string[];
  private readonly baseUrl: string;
  /** Model that answered successfully last time, so dead models are skipped. */
  private resolvedModel: string | null = null;
  /** Last provider failure, exposed so the API can explain a 503 truthfully. */
  private lastFailure: { status: number; hint: string } | null = null;

  /** The model actually in use (the one that answered, else the primary). */
  get modelName(): string {
    return this.resolvedModel ?? this.model;
  }

  /** Human-readable reason for the most recent AI failure (no secrets). */
  get lastFailureReason(): { status: number; hint: string } | null {
    return this.lastFailure;
  }

  constructor(private readonly configService: ConfigService) {
    this.apiKey = this.configService.get<string>('GEMINI_API_KEY');
    // 'gemini-2.0-flash' was retired by Google (the API answers 404 "no longer
    // available"), which surfaced to users as a generic AI 503. The -latest
    // alias always resolves to the current flash model.
    this.model = this.configService.get<string>('GEMINI_MODEL', 'gemini-flash-latest');
    // A key can be valid while the requested model is not available to it
    // (retired/inaccessible models answer 404). Falling back keeps the AI
    // usable instead of reporting a misleading "key missing" error.
    this.fallbackModels = this.configService
      .get<string>(
        'GEMINI_MODEL_FALLBACKS',
        'gemini-2.5-flash,gemini-2.5-flash-lite,gemini-2.0-flash',
      )
      .split(',')
      .map((entry) => entry.trim())
      .filter((entry) => entry.length > 0);
    // Overridable for integration tests / self-hosted proxies.
    this.baseUrl = this.configService
      .get<string>('GEMINI_BASE_URL', 'https://generativelanguage.googleapis.com/v1beta')
      .replace(/\/+$/, '');

    if (this.isConfigured) {
      this.logger.log(`Gemini configured (model: ${this.model})`);
    } else {
      this.logger.log(
        'Gemini NOT configured — AI features gracefully disabled (GEMINI_API_KEY missing)',
      );
    }
  }

  get isConfigured(): boolean {
    return Boolean(this.apiKey);
  }

  /**
   * Analyze the user's own photos into an appearance profile.
   * Doubles as a photo-quality gate: unusable photos return
   * { ok: false, reason } instead of a profile.
   */
  async analyzeAppearancePhotos(
    photos: { mimeType: string; base64: string }[],
  ): Promise<
    { ok: true; profile: GeminiAppearanceProfile } | { ok: false; reason: string } | null
  > {
    if (!this.isConfigured) return null;
    if (!photos.length) return null;

    const parts: Record<string, unknown>[] = [
      { text: PHOTO_ANALYSIS_PROMPT },
      ...photos.slice(0, 4).map((p) => ({
        inline_data: { mime_type: p.mimeType, data: p.base64 },
      })),
    ];

    const text = await this.generate(parts);
    if (!text) return null;

    const parsed = this.extractJson(text);
    if (!parsed) return null;

    if (typeof parsed.error === 'string' && parsed.error.length > 0) {
      this.logger.warn(`Gemini photo check rejected input: ${parsed.error}`);
      return { ok: false, reason: String(parsed.error) };
    }

    const profile = this.toProfile(parsed);
    if (!profile) return null;
    return { ok: true, profile };
  }

  /**
   * Convert a free-text self-description (any language) into a
   * whitelist-locked appearance profile.
   */
  async customizationFromDescription(description: string): Promise<GeminiAppearanceProfile | null> {
    if (!this.isConfigured) return null;
    const trimmed = (description || '').trim().slice(0, 500);
    if (!trimmed) return null;

    const text = await this.generate([
      { text: `${DESCRIPTION_PROMPT}\n\nUser description: ${trimmed}` },
    ]);
    if (!text) return null;

    const parsed = this.extractJson(text);
    if (!parsed || (typeof parsed.error === 'string' && parsed.error)) return null;
    return this.toProfile(parsed);
  }

  /**
   * Generic single-turn generation for HOLOCALL AI features (translate,
   * summarize). Returns null when Gemini is unconfigured or unavailable —
   * callers must degrade honestly, never fabricate output.
   */
  async generateText(prompt: string): Promise<string | null> {
    if (!this.apiKey) {
      return null;
    }
    return this.generate([{ text: prompt }]);
  }

  /**
   * Multi-part generation (text + inline media) for AI features that need
   * more than plain text — e.g. speech-to-text on voice notes.
   * Returns null when unconfigured; callers degrade honestly.
   */
  async generateParts(parts: Record<string, unknown>[]): Promise<string | null> {
    if (!this.apiKey) return null;
    return this.generate(parts);
  }

  // ------------------------------------------------------------------
  // internals
  // ------------------------------------------------------------------

  /** Primary model first, then the model that worked last time, then fallbacks. */
  private modelCandidates(): string[] {
    const ordered = [this.resolvedModel, this.model, ...this.fallbackModels];
    return ordered.filter(
      (model, index): model is string => !!model && ordered.indexOf(model) === index,
    );
  }

  private async generate(parts: Record<string, unknown>[]): Promise<string | null> {
    for (const model of this.modelCandidates()) {
      const attempt = await this.callModel(model, parts);
      if (attempt.ok) {
        this.lastFailure = null;
        if (this.resolvedModel !== model) {
          this.logger.log(`Gemini using model '${model}'`);
          this.resolvedModel = model;
        }
        return attempt.text;
      }
      // A transient/auth failure will fail the same way on every model: stop
      // at the first hard 401/403/429 and only fall back on "model" errors.
      this.lastFailure = { status: attempt.status, hint: this.shortReason(attempt.status) };
      if (!attempt.retryWithAnotherModel) return null;
      this.logger.warn(
        `Gemini model '${model}' unavailable (${attempt.status}) — trying the next one`,
      );
    }
    return null;
  }

  /**
   * Live health probe for the AI provider.
   *
   * Returns the provider's REAL HTTP status instead of a guess: a 503 shown to
   * the user can then be traced to an invalid key (400/403), a missing model
   * (404), a quota (429) or a timeout — never hidden behind "service
   * unavailable". The API key is never echoed; only status + a short reason.
   */
  async probe(): Promise<{
    configured: boolean;
    model: string;
    reachable: boolean;
    status: number;
    detail: string;
  }> {
    if (!this.apiKey) {
      return {
        configured: false,
        model: this.model,
        reachable: false,
        status: 0,
        detail: 'GEMINI_API_KEY is not set at runtime',
      };
    }
    const failures: string[] = [];
    for (const model of this.modelCandidates()) {
      const attempt = await this.callModel(model, [{ text: 'ping' }]);
      if (attempt.ok) {
        this.resolvedModel = model;
        return {
          configured: true,
          model,
          reachable: true,
          status: attempt.status,
          detail: failures.length ? `ok (fallbacks skipped: ${failures.join('; ')})` : 'ok',
        };
      }
      failures.push(`${model}=${attempt.status}`);
      // A rejected key (400/403) fails identically on every model: stop early.
      if (attempt.status === 400 || attempt.status === 403) {
        return {
          configured: true,
          model,
          reachable: false,
          status: attempt.status,
          detail: this.shortReason(attempt.status),
        };
      }
    }
    // Nothing answered: report the status that best explains why, and keep the
    // per-model trail so the cause is never guessed.
    const statuses = failures.map((entry) => Number(entry.split('=')[1] ?? 0));
    const finalStatus = statuses.includes(429)
      ? 429
      : statuses.includes(503)
        ? 503
        : (statuses[statuses.length - 1] ?? 0);
    return {
      configured: true,
      model: this.modelCandidates()[0] ?? this.model,
      reachable: false,
      status: finalStatus,
      detail: `${this.shortReason(finalStatus)} [${failures.join('; ')}]`,
    };
  }

  /** Actionable one-liner for a provider status (never includes the key). */
  private shortReason(status: number): string {
    switch (status) {
      case 400:
      case 403:
        return 'API key rejected by Google (invalid, revoked, or missing AI Studio access)';
      case 404:
        return 'model not available for this key (retired or renamed)';
      case 429:
        return 'quota exhausted for this key (wait and retry, or raise the limit)';
      case 0:
        return 'request failed before reaching Google (network, DNS or timeout)';
      case 200:
        return 'Google accepted the request but returned no usable text (empty or safety-blocked candidate)';
      case 500:
      case 502:
      case 503:
        return 'Google reported a temporary outage — retry shortly';
      default:
        return `provider answered HTTP ${status}`;
    }
  }

  /** One request against one model; never throws. */
  private async callModel(
    model: string,
    parts: Record<string, unknown>[],
  ): Promise<{ ok: boolean; text: string | null; status: number; retryWithAnotherModel: boolean }> {
    const url = `${this.baseUrl}/models/${model}:generateContent?key=${encodeURIComponent(this.apiKey!)}`;
    try {
      const controller = new AbortController();
      const timeout = setTimeout(() => controller.abort(), 30_000);

      const response = await fetch(url, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          contents: [{ role: 'user', parts }],
          generationConfig: { temperature: 0.2, maxOutputTokens: 1024 },
        }),
        signal: controller.signal,
      }).finally(() => clearTimeout(timeout));

      if (!response.ok) {
        const body = await response.text().catch(() => '');
        this.logger.warn(`Gemini HTTP ${response.status} (model ${model}): ${body.slice(0, 300)}`);
        return {
          ok: false,
          text: null,
          status: response.status,
          // 404/400 → this model is not available to this key.
          // 503 → this particular model is overloaded; a sibling model can still
          // answer, so falling through is what turns an outage into a reply.
          // 429 → Google's free-tier quota is per model, so a sibling model may
          // still have credit. Transient provider/server errors can also be
          // model-specific; try a sibling before returning an outage to users.
          retryWithAnotherModel:
            response.status === 400 ||
            response.status === 404 ||
            response.status === 429 ||
            response.status === 500 ||
            response.status === 502 ||
            response.status === 503 ||
            response.status === 504,
        };
      }

      const data = (await response.json()) as {
        candidates?: { content?: { parts?: { text?: string }[] } }[];
      };
      const text =
        data.candidates?.[0]?.content?.parts
          ?.map((p) => p.text || '')
          .join('')
          .trim() || '';
      if (!text) {
        // HTTP 200 is not a successful completion when Gemini filtered the
        // candidate or returned no text. Try sibling models instead of
        // short-circuiting the whole fallback chain with a misleading null.
        return {
          ok: false,
          text: null,
          status: response.status,
          retryWithAnotherModel: true,
        };
      }
      return {
        ok: true,
        text,
        status: response.status,
        retryWithAnotherModel: false,
      };
    } catch (err) {
      this.logger.warn(
        `Gemini request failed (model ${model}): ${err instanceof Error ? err.message : String(err)}`,
      );
      return { ok: false, text: null, status: 0, retryWithAnotherModel: true };
    }
  }

  private extractJson(text: string): Record<string, unknown> | null {
    try {
      const cleaned = text.replace(/```json|```/g, '').trim();
      const start = cleaned.indexOf('{');
      const end = cleaned.lastIndexOf('}');
      if (start === -1 || end <= start) return null;
      return JSON.parse(cleaned.slice(start, end + 1)) as Record<string, unknown>;
    } catch {
      return null;
    }
  }

  /** Whitelist-lock every value; drop anything outside the presets. */
  private toProfile(parsed: Record<string, unknown>): GeminiAppearanceProfile | null {
    const profile: GeminiAppearanceProfile = {};

    const outfit = parsed.outfit as Record<string, unknown> | undefined;
    if (outfit && typeof outfit === 'object') {
      profile.outfit = {
        ...this.enumField('outfit.style', outfit.style),
        ...this.colorField('outfit.primaryColor', outfit.primaryColor),
        ...this.colorField('outfit.secondaryColor', outfit.secondaryColor),
        ...this.enumField('outfit.shoes', outfit.shoes),
        ...this.enumField('outfit.accessory', outfit.accessory),
      };
    }

    const appearance = parsed.appearance as Record<string, unknown> | undefined;
    if (appearance && typeof appearance === 'object') {
      profile.appearance = {
        ...this.enumField('appearance.hairStyle', appearance.hairStyle),
        ...this.colorField('appearance.hairColor', appearance.hairColor),
        ...this.colorField('appearance.eyeColor', appearance.eyeColor),
        ...this.stringField('appearance.skinTone', appearance.skinTone),
        ...this.enumField('appearance.bodyBuild', appearance.bodyBuild),
      };
    }

    const pose = parsed.pose as Record<string, unknown> | undefined;
    if (pose && typeof pose === 'object') {
      profile.pose = { ...this.enumField('pose.style', pose.style) };
    }

    const background = parsed.background as Record<string, unknown> | undefined;
    if (background && typeof background === 'object') {
      profile.background = { ...this.enumField('background.scene', background.scene) };
    }

    const hasAny =
      (profile.outfit && Object.keys(profile.outfit).length > 0) ||
      (profile.appearance && Object.keys(profile.appearance).length > 0) ||
      (profile.pose && Object.keys(profile.pose).length > 0) ||
      (profile.background && Object.keys(profile.background).length > 0);

    return hasAny ? profile : null;
  }

  private enumField(key: string, value: unknown): Record<string, string> {
    const allowed = ENUM_MAPS[key];
    if (allowed && typeof value === 'string' && allowed.includes(value)) {
      // nested key like "outfit.style" -> { outfit: { style } } flattened per sub-object
      const [, field] = key.split('.');
      return { [field]: value };
    }
    return {};
  }

  private colorField(key: string, value: unknown): Record<string, string> {
    const max = MAX_STRING_FIELDS[key] || 9;
    if (typeof value === 'string' && HEX_RE.test(value) && value.length <= max) {
      const [, field] = key.split('.');
      return { [field]: value };
    }
    return {};
  }

  private stringField(key: string, value: unknown): Record<string, string> {
    const max = MAX_STRING_FIELDS[key] || 20;
    if (typeof value === 'string' && value.length > 0 && value.length <= max) {
      const [, field] = key.split('.');
      return { [field]: value };
    }
    return {};
  }
}
