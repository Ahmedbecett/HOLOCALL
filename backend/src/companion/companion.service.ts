import { BadRequestException, Injectable, Logger } from '@nestjs/common';
import { GeminiService } from '../ai/gemini.service';
import { COMPANION_PERSONAS, CompanionPersona, findPersona } from './companion.personas';

/** One turn of the conversation as the client stores it. */
export interface CompanionTurn {
  role: 'user' | 'assistant';
  text: string;
}

/** Persona data safe to ship to the client (no prompt, no internal notes). */
export interface CompanionPersonaView {
  id: string;
  name: string;
  tagline: string;
  language: string;
  palette: number;
  voice: 'feminine' | 'masculine';
  greeting: string;
}

export interface CompanionReply {
  ok: true;
  personaId: string;
  reply: string;
  latencyMs: number;
}

const MAX_TURNS = 12;
const MAX_TURN_CHARS = 1200;
const MAX_REPLY_CHARS = 600;

/**
 * SYSTEM A — HOLOCALL AI 3D Companion.
 *
 * Stateless by design: the client owns the transcript and sends the last turns
 * back with every request. Nothing is written to the database, so the AI
 * companion can never leak into — or be confused with — the real-human chat,
 * call, contact or moment tables (SYSTEM B). No audio or video is stored.
 */
@Injectable()
export class CompanionService {
  private readonly logger = new Logger(CompanionService.name);

  constructor(private readonly gemini: GeminiService) {}

  get isConfigured(): boolean {
    return this.gemini.isConfigured;
  }

  listPersonas(): CompanionPersonaView[] {
    return COMPANION_PERSONAS.map((p) => this.toView(p));
  }

  /**
   * Produce one reply for the given persona.
   * Returns null when the model is unavailable so the caller can answer 503
   * instead of inventing a fake answer.
   */
  async reply(
    personaId: string,
    turns: CompanionTurn[],
    language?: string,
  ): Promise<CompanionReply | null> {
    const persona = findPersona(personaId);
    if (!persona) throw new BadRequestException(`Unknown persona: ${personaId}`);
    if (!this.gemini.isConfigured) return null;

    const history = this.sanitize(turns);
    if (!history.length) throw new BadRequestException('No user message');

    const prompt = this.buildPrompt(persona, history, language);
    const startedAt = Date.now();
    const raw = await this.gemini.generateParts([{ text: prompt }]);
    if (!raw) {
      this.logger.warn(`Companion (${persona.id}) produced no reply`);
      return null;
    }

    const reply = this.cleanReply(raw);
    if (!reply) return null;

    return {
      ok: true,
      personaId: persona.id,
      reply,
      latencyMs: Date.now() - startedAt,
    };
  }

  /**
   * Normalise client input: keep the last MAX_TURNS turns, cap each turn, drop
   * empty/unknown roles, and ensure the transcript starts with the user so a
   * crafted payload cannot swap the assistant/system wording.
   */
  sanitize(turns: CompanionTurn[] | undefined): CompanionTurn[] {
    if (!Array.isArray(turns)) return [];
    const cleaned: CompanionTurn[] = [];
    for (const turn of turns.slice(-MAX_TURNS)) {
      if (!turn || typeof turn.text !== 'string') continue;
      // Only the two roles the prompt understands. Anything else (crafted
      // "system" turns) is dropped instead of being coerced into "user".
      if (turn.role !== 'user' && turn.role !== 'assistant') continue;
      const role = turn.role;
      const text = turn.text.trim().slice(0, MAX_TURN_CHARS);
      if (!text) continue;
      cleaned.push({ role, text });
    }
    while (cleaned.length && cleaned[0].role === 'assistant') cleaned.shift();
    return cleaned;
  }

  private buildPrompt(
    persona: CompanionPersona,
    history: CompanionTurn[],
    language?: string,
  ): string {
    const lines = history.map((t) => `${t.role === 'user' ? 'User' : persona.name}: ${t.text}`);
    const languageHint =
      language && /^[a-z]{2}(-[A-Za-z0-9]{2,8})?$/.test(language)
        ? `\nThe user's device language is "${language}". If the user mixes languages, answer in "${language}".`
        : '';
    return `${persona.systemPrompt}${languageHint}

Conversation so far:
${lines.join('\n')}

Reply as ${persona.name} in the user's language, spoken style, at most three short sentences.`;
  }

  /** Strip markdown/SSML-ish noise that sounds wrong through text-to-speech. */
  private cleanReply(raw: string): string {
    let text = raw.trim();
    text = text.replace(/^\s*```[\s\S]*?```\s*/g, '');
    text = text.replace(/^#+\s*/gm, '');
    text = text.replace(/[*_`>]/g, '');
    text = text.replace(/\[(.*?)\]\((.*?)\)/g, '$1');
    text = text.replace(/\n{2,}/g, ' ').replace(/\n/g, ' ');
    text = text.replace(/\s{2,}/g, ' ').trim();
    if (text.length > MAX_REPLY_CHARS) {
      const cut = text.slice(0, MAX_REPLY_CHARS);
      const lastStop = Math.max(
        cut.lastIndexOf('. '),
        cut.lastIndexOf('؟ '),
        cut.lastIndexOf('! '),
      );
      text = lastStop > 80 ? cut.slice(0, lastStop + 1) : cut;
    }
    return text.trim();
  }

  private toView(p: CompanionPersona): CompanionPersonaView {
    return {
      id: p.id,
      name: p.name,
      tagline: p.tagline,
      language: p.language,
      palette: p.palette,
      voice: p.voice,
      greeting: p.greeting,
    };
  }
}
