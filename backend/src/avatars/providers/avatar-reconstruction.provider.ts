import { Injectable, Logger } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import * as fs from 'fs';
import * as path from 'path';
import { createHash } from 'crypto';
import { StorageService } from '../../storage/storage.service';
import { GeminiService, GeminiAppearanceProfile } from '../../ai/gemini.service';
import {
  AvatarAppearanceProfile,
  createAvatarPreviewPng,
  createParametricAvatarGlb,
} from './avatar-glb.factory';

export interface ReconstructionResult {
  modelStorageKey: string;
  previewStorageKey: string;
  modelSize: number;
  previewSize: number;
  modelBuffer?: Buffer;
  previewBuffer?: Buffer;
}

export interface ProviderUploadResult {
  providerJobId: string;
  /**
   * AI-derived appearance (Gemini vision over the user's own photos).
   * null when Gemini is unconfigured, unreachable, or the photos were
   * rejected — in every case the pipeline continues with the default look.
   */
  appearance: GeminiAppearanceProfile | null;
  appearanceSource: 'photo-analysis' | 'local-preset';
  /** Non-null when the photos could not supply a Gemini appearance profile. */
  photoNotice: string | null;
}

export type SupportedReconstructionProvider = 'parametric' | 'meshy' | 'tripo' | 'http';

/** Structured provider failure with a stable errorCode (never leaks raw 500s or API keys). */
export class AvatarReconstructionError extends Error {
  constructor(
    public readonly code: string,
    message: string,
    public readonly retryable: boolean = false,
  ) {
    super(message);
    this.name = 'AvatarReconstructionError';
  }
}

const GLB_MAGIC_LE = 0x46546c67; // ASCII "glTF"
const DEFAULT_MAX_MODEL_BYTES = 52_428_800; // 50 MB
const DEFAULT_POLL_TIMEOUT_MS = 180_000;
const DEFAULT_POLL_INTERVAL_MS = 3_000;
const DEFAULT_MAX_JOBS_PER_HOUR = 20;
const MAX_FETCH_RETRIES = 3;

interface LoadedPhoto {
  mimeType: string;
  base64: string;
  buffer: Buffer;
}

/**
 * Pluggable 3D human reconstruction layer behind Bull (`avatar-reconstruction`).
 *
 * Selected via `AVATAR_RECON_PROVIDER`:
 *  - `parametric` (default, alias `placeholder`): local rigged parametric GLB +
 *    optional Gemini photo appearance analysis. Works with zero vendor keys.
 *  - `meshy`: Meshy Image-to-3D / Multi-Image-to-3D REST API (`AVATAR_RECON_API_KEY`).
 *  - `tripo`: Tripo3D v2 OpenAPI (`AVATAR_RECON_API_KEY`).
 *  - `http`:  Generic specialist reconstruction microservice (Lume / Tao AI /
 *    self-hosted TripoSR / Hunyuan3D) configured via `AVATAR_RECON_API_URL` and
 *    optional `AVATAR_RECON_API_KEY`.
 *
 * Storage security invariant: input photos are read exclusively from the
 * caller's private namespace (`uploads/<userId>/...`) via StorageService and
 * outputs are written exclusively to `avatars/<userId>/...`.
 */
@Injectable()
export class AvatarReconstructionProvider {
  private readonly logger = new Logger(AvatarReconstructionProvider.name);
  private readonly provider: SupportedReconstructionProvider;
  private readonly apiKey: string | undefined;
  private readonly apiUrl: string | undefined;
  private readonly pollTimeoutMs: number;
  private readonly pollIntervalMs: number;
  private readonly maxJobsPerHour: number;
  private readonly maxModelBytes: number;
  private readonly fallbackToParametric: boolean;

  /** Sliding-window timestamps (ms) of external provider jobs to cap vendor spend. */
  private readonly recentExternalJobTimestamps: number[] = [];

  constructor(
    private readonly configService: ConfigService,
    private readonly geminiService: GeminiService,
  ) {
    const rawProvider = (
      this.configService.get<string>('AVATAR_RECON_PROVIDER', 'parametric') || 'parametric'
    )
      .trim()
      .toLowerCase();

    this.provider = this.normalizeProvider(rawProvider);
    this.apiKey = this.configService.get<string>('AVATAR_RECON_API_KEY')?.trim() || undefined;
    this.apiUrl =
      this.configService.get<string>('AVATAR_RECON_API_URL')?.trim().replace(/\/+$/, '') ||
      undefined;
    this.pollTimeoutMs = Math.max(
      1_000,
      Number(this.configService.get<number>('AVATAR_RECON_POLL_TIMEOUT_MS')) ||
        DEFAULT_POLL_TIMEOUT_MS,
    );
    this.pollIntervalMs = Math.max(
      10,
      Number(this.configService.get<number>('AVATAR_RECON_POLL_INTERVAL_MS')) ||
        DEFAULT_POLL_INTERVAL_MS,
    );
    this.maxJobsPerHour = Math.max(
      1,
      Number(this.configService.get<number>('AVATAR_RECON_MAX_JOBS_PER_HOUR')) ||
        DEFAULT_MAX_JOBS_PER_HOUR,
    );
    this.maxModelBytes = Math.max(
      1024,
      Number(this.configService.get<number>('MAX_AVATAR_FILE_SIZE')) || DEFAULT_MAX_MODEL_BYTES,
    );
    const fb = this.configService.get<string | boolean>('AVATAR_RECON_FALLBACK_TO_PARAMETRIC');
    this.fallbackToParametric = fb === true || String(fb).toLowerCase() === 'true';

    this.logger.log(
      `AvatarReconstructionProvider initialized: provider=${this.provider}, fallbackToParametric=${this.fallbackToParametric}`,
    );
  }

  get activeProvider(): SupportedReconstructionProvider {
    return this.provider;
  }

  /**
   * Upload consented user photos to the active reconstruction provider.
   * Returns a provider job ID plus the optional Gemini appearance profile.
   */
  async uploadFiles(
    inputFileKeys: string[],
    storageService: StorageService,
  ): Promise<ProviderUploadResult> {
    this.logger.log(`Uploading ${inputFileKeys.length} file(s) via provider=${this.provider}`);

    // Load up to 4 private user photos once from StorageService.
    const photos = await this.loadPhotos(inputFileKeys, storageService);

    // Optional Gemini vision analysis selects safe, whitelisted customization presets.
    const analysis = await this.analyzePhotos(photos);
    const appearance = analysis?.profile ?? this.defaultAppearance(inputFileKeys);
    const basePhotoNotice =
      analysis?.reason ??
      (analysis
        ? null
        : this.geminiService.isConfigured
          ? 'Vision analysis was unavailable; appearance presets defaulted locally.'
          : 'Vision analysis is not configured; appearance presets defaulted locally.');

    if (this.provider === 'parametric') {
      return {
        providerJobId: `local-job-${Date.now()}`,
        appearance,
        appearanceSource: analysis?.profile ? 'photo-analysis' : 'local-preset',
        photoNotice: basePhotoNotice,
      };
    }

    // External photorealistic 3D reconstruction provider path.
    try {
      this.enforceExternalQuota();
      if (!photos.length) {
        throw new AvatarReconstructionError(
          'NO_INPUT_PHOTOS',
          'No readable input photos were found for 3D face reconstruction.',
          false,
        );
      }

      const providerJobId = await this.submitExternalJob(photos, appearance);
      this.recentExternalJobTimestamps.push(Date.now());
      return {
        providerJobId,
        appearance,
        appearanceSource: analysis?.profile ? 'photo-analysis' : 'local-preset',
        photoNotice: analysis?.reason ?? null,
      };
    } catch (error) {
      if (this.fallbackToParametric) {
        const reason = error instanceof Error ? error.message : String(error);
        this.logger.warn(
          `External provider '${this.provider}' failed during upload (${reason}); falling back to parametric avatar`,
        );
        return {
          providerJobId: `local-fallback-${Date.now()}`,
          appearance,
          appearanceSource: analysis?.profile ? 'photo-analysis' : 'local-preset',
          photoNotice: `3D provider unavailable (${reason}); generated parametric fallback avatar.`,
        };
      }
      throw this.wrapProviderError(error);
    }
  }

  /**
   * Execute or poll 3D reconstruction until a validated GLB + preview are ready.
   */
  async processAvatar(
    providerJobId: string,
    appearance: GeminiAppearanceProfile | null,
  ): Promise<ReconstructionResult> {
    const profile: AvatarAppearanceProfile = appearance ?? this.defaultAppearance([]);

    if (
      this.provider === 'parametric' ||
      providerJobId.startsWith('local-job-') ||
      providerJobId.startsWith('local-fallback-')
    ) {
      return this.generateParametricResult(profile);
    }

    try {
      const { modelUrl, previewUrl } = await this.pollExternalJob(providerJobId);
      const modelBuffer = await this.downloadBinary(modelUrl, 'model');
      this.assertValidGlb(modelBuffer);

      let previewBuffer: Buffer;
      if (previewUrl) {
        try {
          previewBuffer = await this.downloadBinary(previewUrl, 'preview');
        } catch (previewErr) {
          this.logger.warn(
            `Preview download failed (${previewErr instanceof Error ? previewErr.message : previewErr}); generating local preview`,
          );
          previewBuffer = await createAvatarPreviewPng(profile);
        }
      } else {
        previewBuffer = await createAvatarPreviewPng(profile);
      }

      return {
        modelStorageKey: '',
        previewStorageKey: '',
        modelSize: modelBuffer.byteLength,
        previewSize: previewBuffer.byteLength,
        modelBuffer,
        previewBuffer,
      };
    } catch (error) {
      if (this.fallbackToParametric) {
        const reason = error instanceof Error ? error.message : String(error);
        this.logger.warn(
          `External provider '${this.provider}' failed during processing (${reason}); falling back to parametric avatar`,
        );
        return this.generateParametricResult(profile);
      }
      throw this.wrapProviderError(error);
    }
  }

  /** Store the reconstructed GLB and preview under the user's private keys. */
  async downloadResult(
    result: ReconstructionResult,
    modelKey: string,
    previewKey: string,
    storageService: StorageService,
  ): Promise<void> {
    const assetsDir = path.join(process.cwd(), 'assets');
    const glb = result.modelBuffer ?? fs.readFileSync(path.join(assetsDir, 'default_avatar.glb'));
    const preview =
      result.previewBuffer ?? fs.readFileSync(path.join(assetsDir, 'default_avatar_preview.png'));

    this.assertValidGlb(glb);

    await storageService.putObject(modelKey, glb, 'model/gltf-binary');
    await storageService.putObject(previewKey, preview, 'image/png');

    result.modelStorageKey = modelKey;
    result.previewStorageKey = previewKey;
    result.modelSize = glb.byteLength;
    result.previewSize = preview.byteLength;

    this.logger.log(
      `Avatar stored (${this.provider}): ${modelKey} (${glb.byteLength} bytes, preview ${preview.byteLength} bytes)`,
    );
  }

  // ------------------------------------------------------------------
  // External Provider Adapters (Meshy / Tripo3D / Generic HTTP)
  // ------------------------------------------------------------------

  private async submitExternalJob(
    photos: LoadedPhoto[],
    appearance: GeminiAppearanceProfile | null,
  ): Promise<string> {
    switch (this.provider) {
      case 'meshy':
        return this.submitMeshyJob(photos);
      case 'tripo':
        return this.submitTripoJob(photos);
      case 'http':
        return this.submitGenericHttpJob(photos, appearance);
      default:
        return `local-job-${Date.now()}`;
    }
  }

  private async pollExternalJob(
    providerJobId: string,
  ): Promise<{ modelUrl: string; previewUrl?: string }> {
    const deadline = Date.now() + this.pollTimeoutMs;
    let attempt = 0;

    while (Date.now() < deadline) {
      attempt++;
      const status = await this.fetchExternalJobStatus(providerJobId);
      if (status.state === 'SUCCEEDED' && status.modelUrl) {
        return { modelUrl: status.modelUrl, previewUrl: status.previewUrl };
      }
      if (status.state === 'FAILED') {
        throw new AvatarReconstructionError(
          'PROVIDER_FAILED',
          status.error || `3D reconstruction provider (${this.provider}) failed to process photos.`,
          false,
        );
      }

      const backoff = Math.min(this.pollIntervalMs * Math.min(attempt, 4), 12_000);
      const remaining = deadline - Date.now();
      if (remaining <= 0) break;
      await this.sleep(Math.min(backoff, remaining));
    }

    throw new AvatarReconstructionError(
      'PROVIDER_TIMEOUT',
      `3D reconstruction timed out after ${Math.round(this.pollTimeoutMs / 1000)}s.`,
      true,
    );
  }

  private async fetchExternalJobStatus(providerJobId: string): Promise<{
    state: 'PENDING' | 'SUCCEEDED' | 'FAILED';
    modelUrl?: string;
    previewUrl?: string;
    error?: string;
  }> {
    switch (this.provider) {
      case 'meshy':
        return this.pollMeshyJob(providerJobId);
      case 'tripo':
        return this.pollTripoJob(providerJobId);
      case 'http':
        return this.pollGenericHttpJob(providerJobId);
      default:
        return { state: 'FAILED', error: 'Unsupported provider state' };
    }
  }

  // ---- Meshy API v1 (image-to-3d / multi-image-to-3d) ----------------

  private meshyBaseUrl(): string {
    return this.apiUrl || 'https://api.meshy.ai/openapi/v1';
  }

  private requireApiKey(providerName: string): string {
    if (!this.apiKey) {
      throw new AvatarReconstructionError(
        'PROVIDER_NOT_CONFIGURED',
        `3D reconstruction provider '${providerName}' requires AVATAR_RECON_API_KEY.`,
        false,
      );
    }
    return this.apiKey;
  }

  private async submitMeshyJob(photos: LoadedPhoto[]): Promise<string> {
    const key = this.requireApiKey('meshy');
    const dataUris = photos.slice(0, 4).map((p) => `data:${p.mimeType};base64,${p.base64}`);
    const isMulti = dataUris.length > 1;
    const endpoint = isMulti
      ? `${this.meshyBaseUrl()}/multi-image-to-3d`
      : `${this.meshyBaseUrl()}/image-to-3d`;

    const payload = isMulti
      ? {
          image_urls: dataUris,
          should_remesh: true,
          should_texture: true,
          enable_pbr: true,
          topology: 'triangle',
          target_polycount: 30000,
        }
      : {
          image_url: dataUris[0],
          should_remesh: true,
          should_texture: true,
          enable_pbr: true,
          topology: 'triangle',
          target_polycount: 30000,
        };

    const json = await this.fetchJson<{ result?: string; id?: string }>(endpoint, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${key}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify(payload),
    });

    const taskId = json.result || json.id;
    if (!taskId) {
      throw new AvatarReconstructionError(
        'PROVIDER_BAD_RESPONSE',
        'Meshy did not return a reconstruction task ID.',
        true,
      );
    }
    return `${isMulti ? 'meshy-multi:' : 'meshy-single:'}${taskId}`;
  }

  private async pollMeshyJob(providerJobId: string): Promise<{
    state: 'PENDING' | 'SUCCEEDED' | 'FAILED';
    modelUrl?: string;
    previewUrl?: string;
    error?: string;
  }> {
    const key = this.requireApiKey('meshy');
    const isMulti = providerJobId.startsWith('meshy-multi:');
    const taskId = providerJobId.replace(/^meshy-(?:multi|single):/, '');
    const endpoint = isMulti
      ? `${this.meshyBaseUrl()}/multi-image-to-3d/${encodeURIComponent(taskId)}`
      : `${this.meshyBaseUrl()}/image-to-3d/${encodeURIComponent(taskId)}`;

    const json = await this.fetchJson<{
      status?: string;
      model_urls?: { glb?: string };
      thumbnail_url?: string;
      task_error?: { message?: string };
    }>(endpoint, {
      method: 'GET',
      headers: { Authorization: `Bearer ${key}` },
    });

    const st = (json.status || '').toUpperCase();
    if (st === 'SUCCEEDED') {
      const glbUrl = json.model_urls?.glb;
      if (!glbUrl) {
        return { state: 'FAILED', error: 'Meshy completed without a GLB download URL.' };
      }
      return { state: 'SUCCEEDED', modelUrl: glbUrl, previewUrl: json.thumbnail_url };
    }
    if (st === 'FAILED' || st === 'EXPIRED' || st === 'CANCELED') {
      return {
        state: 'FAILED',
        error: json.task_error?.message || `Meshy job ended with status ${st}.`,
      };
    }
    return { state: 'PENDING' };
  }

  // ---- Tripo3D API v2 ------------------------------------------------

  private tripoBaseUrl(): string {
    return this.apiUrl || 'https://api.tripo3d.ai/v2/openapi';
  }

  private async submitTripoJob(photos: LoadedPhoto[]): Promise<string> {
    const key = this.requireApiKey('tripo');
    const primary = photos[0];
    const ext = primary.mimeType.includes('png') ? 'png' : 'jpeg';

    const form = new FormData();
    form.append('file', new Blob([new Uint8Array(primary.buffer)], { type: primary.mimeType }), `face.${ext}`);

    const uploadRes = await this.fetchJson<{ data?: { image_token?: string } }>(
      `${this.tripoBaseUrl()}/upload`,
      {
        method: 'POST',
        headers: { Authorization: `Bearer ${key}` },
        body: form,
      },
    );
    const imageToken = uploadRes.data?.image_token;
    if (!imageToken) {
      throw new AvatarReconstructionError(
        'PROVIDER_BAD_RESPONSE',
        'Tripo3D upload did not return an image token.',
        true,
      );
    }

    const taskRes = await this.fetchJson<{ data?: { task_id?: string } }>(
      `${this.tripoBaseUrl()}/task`,
      {
        method: 'POST',
        headers: {
          Authorization: `Bearer ${key}`,
          'Content-Type': 'application/json',
        },
        body: JSON.stringify({
          type: 'image_to_model',
          file: { type: ext, file_token: imageToken },
          texture: true,
          pbr: true,
        }),
      },
    );
    const taskId = taskRes.data?.task_id;
    if (!taskId) {
      throw new AvatarReconstructionError(
        'PROVIDER_BAD_RESPONSE',
        'Tripo3D did not return a task_id.',
        true,
      );
    }
    return `tripo:${taskId}`;
  }

  private async pollTripoJob(providerJobId: string): Promise<{
    state: 'PENDING' | 'SUCCEEDED' | 'FAILED';
    modelUrl?: string;
    previewUrl?: string;
    error?: string;
  }> {
    const key = this.requireApiKey('tripo');
    const taskId = providerJobId.replace(/^tripo:/, '');
    const res = await this.fetchJson<{
      data?: {
        status?: string;
        output?: { model?: string; pbr_model?: string; rendered_image?: string };
      };
    }>(`${this.tripoBaseUrl()}/task/${encodeURIComponent(taskId)}`, {
      method: 'GET',
      headers: { Authorization: `Bearer ${key}` },
    });

    const st = (res.data?.status || '').toLowerCase();
    if (st === 'success') {
      const modelUrl = res.data?.output?.pbr_model || res.data?.output?.model;
      if (!modelUrl) {
        return { state: 'FAILED', error: 'Tripo3D completed without a GLB model URL.' };
      }
      return {
        state: 'SUCCEEDED',
        modelUrl,
        previewUrl: res.data?.output?.rendered_image,
      };
    }
    if (st === 'failed' || st === 'cancelled' || st === 'banned' || st === 'expired') {
      return { state: 'FAILED', error: `Tripo3D job ended with status ${st}.` };
    }
    return { state: 'PENDING' };
  }

  // ---- Generic HTTP specialist provider (Lume / Tao AI / self-hosted) -

  private requireHttpBaseUrl(): string {
    if (!this.apiUrl) {
      throw new AvatarReconstructionError(
        'PROVIDER_NOT_CONFIGURED',
        "3D reconstruction provider 'http' requires AVATAR_RECON_API_URL.",
        false,
      );
    }
    return this.apiUrl;
  }

  private async submitGenericHttpJob(
    photos: LoadedPhoto[],
    appearance: GeminiAppearanceProfile | null,
  ): Promise<string> {
    const base = this.requireHttpBaseUrl();
    const headers: Record<string, string> = { 'Content-Type': 'application/json' };
    if (this.apiKey) headers.Authorization = `Bearer ${this.apiKey}`;

    const res = await this.fetchJson<{ jobId?: string; id?: string }>(`${base}/jobs`, {
      method: 'POST',
      headers,
      body: JSON.stringify({
        photos: photos.slice(0, 4).map((p) => ({ mimeType: p.mimeType, base64: p.base64 })),
        appearance,
      }),
    });
    const jobId = res.jobId || res.id;
    if (!jobId) {
      throw new AvatarReconstructionError(
        'PROVIDER_BAD_RESPONSE',
        'Custom 3D provider did not return a jobId.',
        true,
      );
    }
    return `http:${jobId}`;
  }

  private async pollGenericHttpJob(providerJobId: string): Promise<{
    state: 'PENDING' | 'SUCCEEDED' | 'FAILED';
    modelUrl?: string;
    previewUrl?: string;
    error?: string;
  }> {
    const base = this.requireHttpBaseUrl();
    const jobId = providerJobId.replace(/^http:/, '');
    const headers: Record<string, string> = {};
    if (this.apiKey) headers.Authorization = `Bearer ${this.apiKey}`;

    const res = await this.fetchJson<{
      status?: string;
      modelUrl?: string;
      previewUrl?: string;
      error?: string;
    }>(`${base}/jobs/${encodeURIComponent(jobId)}`, {
      method: 'GET',
      headers,
    });

    const st = (res.status || '').toUpperCase();
    if (st === 'SUCCEEDED' || st === 'COMPLETED') {
      if (!res.modelUrl) {
        return { state: 'FAILED', error: 'Custom 3D provider completed without a modelUrl.' };
      }
      return { state: 'SUCCEEDED', modelUrl: res.modelUrl, previewUrl: res.previewUrl };
    }
    if (st === 'FAILED' || st === 'ERROR' || st === 'CANCELLED') {
      return { state: 'FAILED', error: res.error || `Custom 3D provider failed (${st}).` };
    }
    return { state: 'PENDING' };
  }

  // ------------------------------------------------------------------
  // Shared Helpers (Quota, Retries, Binary Validation, Gemini Vision)
  // ------------------------------------------------------------------

  private normalizeProvider(raw: string): SupportedReconstructionProvider {
    if (raw === 'placeholder' || raw === 'parametric' || raw === '') return 'parametric';
    if (raw === 'meshy' || raw === 'tripo' || raw === 'http') return raw;
    this.logger.warn(
      `Unknown AVATAR_RECON_PROVIDER='${raw}' — defaulting safely to 'parametric'`,
    );
    return 'parametric';
  }

  private enforceExternalQuota(): void {
    const cutoff = Date.now() - 60 * 60 * 1000;
    while (this.recentExternalJobTimestamps.length && this.recentExternalJobTimestamps[0] < cutoff) {
      this.recentExternalJobTimestamps.shift();
    }
    if (this.recentExternalJobTimestamps.length >= this.maxJobsPerHour) {
      throw new AvatarReconstructionError(
        'PROVIDER_QUOTA_EXCEEDED',
        '3D reconstruction hourly capacity limit reached. Please retry later.',
        true,
      );
    }
  }

  private async fetchJson<T>(url: string, init: RequestInit): Promise<T> {
    let lastError: unknown;
    for (let attempt = 1; attempt <= MAX_FETCH_RETRIES; attempt++) {
      try {
        const controller = new AbortController();
        const timer = setTimeout(() => controller.abort(), 30_000);
        const response = await fetch(url, { ...init, signal: controller.signal }).finally(() =>
          clearTimeout(timer),
        );

        if (response.ok) {
          return (await response.json()) as T;
        }

        const status = response.status;
        const bodySnippet = (await response.text().catch(() => '')).slice(0, 240);
        if (status === 401 || status === 403) {
          throw new AvatarReconstructionError(
            'PROVIDER_AUTH_FAILED',
            `3D provider rejected credentials (HTTP ${status}).`,
            false,
          );
        }
        if (status === 429 || status >= 500) {
          lastError = new AvatarReconstructionError(
            status === 429 ? 'PROVIDER_RATE_LIMITED' : 'PROVIDER_UPSTREAM_ERROR',
            `3D provider temporarily unavailable (HTTP ${status}).`,
            true,
          );
          if (attempt < MAX_FETCH_RETRIES) {
            await this.sleep(Math.min(500 * attempt, 2_000));
            continue;
          }
          throw lastError;
        }
        throw new AvatarReconstructionError(
          'PROVIDER_REQUEST_FAILED',
          `3D provider returned HTTP ${status}: ${bodySnippet || 'bad request'}`,
          false,
        );
      } catch (err) {
        if (err instanceof AvatarReconstructionError && !err.retryable) throw err;
        lastError = err;
        if (attempt < MAX_FETCH_RETRIES) {
          await this.sleep(Math.min(500 * attempt, 2_000));
        }
      }
    }
    throw this.wrapProviderError(lastError);
  }

  private async downloadBinary(url: string, label: string): Promise<Buffer> {
    let lastError: unknown;
    for (let attempt = 1; attempt <= MAX_FETCH_RETRIES; attempt++) {
      try {
        const controller = new AbortController();
        const timer = setTimeout(() => controller.abort(), 45_000);
        const response = await fetch(url, { method: 'GET', signal: controller.signal }).finally(
          () => clearTimeout(timer),
        );
        if (!response.ok) {
          throw new AvatarReconstructionError(
            'PROVIDER_DOWNLOAD_FAILED',
            `Failed to download reconstructed ${label} (HTTP ${response.status}).`,
            response.status >= 500 || response.status === 429,
          );
        }
        const buf = Buffer.from(await response.arrayBuffer());
        if (!buf.byteLength) {
          throw new AvatarReconstructionError(
            'PROVIDER_EMPTY_DOWNLOAD',
            `Reconstructed ${label} download was empty.`,
            true,
          );
        }
        if (label === 'model' && buf.byteLength > this.maxModelBytes) {
          throw new AvatarReconstructionError(
            'PROVIDER_MODEL_TOO_LARGE',
            `Reconstructed GLB exceeds maximum allowed size (${this.maxModelBytes} bytes).`,
            false,
          );
        }
        return buf;
      } catch (err) {
        if (err instanceof AvatarReconstructionError && !err.retryable) throw err;
        lastError = err;
        if (attempt < MAX_FETCH_RETRIES) {
          await this.sleep(Math.min(500 * attempt, 2_000));
        }
      }
    }
    throw this.wrapProviderError(lastError);
  }

  private assertValidGlb(buffer: Buffer): void {
    if (!buffer || buffer.byteLength < 20 || buffer.readUInt32LE(0) !== GLB_MAGIC_LE) {
      throw new AvatarReconstructionError(
        'PROVIDER_INVALID_GLB',
        'Reconstruction provider returned an invalid GLB binary.',
        false,
      );
    }
  }

  private wrapProviderError(error: unknown): AvatarReconstructionError {
    if (error instanceof AvatarReconstructionError) return error;
    const message = error instanceof Error ? error.message : String(error);
    return new AvatarReconstructionError(
      'PROVIDER_ERROR',
      `Avatar reconstruction failed safely: ${message}`,
      false,
    );
  }

  private async generateParametricResult(
    profile: AvatarAppearanceProfile,
  ): Promise<ReconstructionResult> {
    const modelBuffer = createParametricAvatarGlb(profile);
    const previewBuffer = await createAvatarPreviewPng(profile);
    return {
      modelStorageKey: '',
      previewStorageKey: '',
      modelSize: modelBuffer.byteLength,
      previewSize: previewBuffer.byteLength,
      modelBuffer,
      previewBuffer,
    };
  }

  private async loadPhotos(
    inputFileKeys: string[],
    storageService: StorageService,
  ): Promise<LoadedPhoto[]> {
    const photos: LoadedPhoto[] = [];
    for (const key of inputFileKeys.slice(0, 4)) {
      try {
        const { body, contentType } = await storageService.getObject(key);
        if (!body.byteLength) continue;
        photos.push({
          mimeType: contentType || 'image/jpeg',
          base64: body.toString('base64'),
          buffer: body,
        });
      } catch (err) {
        this.logger.warn(
          `Could not read input photo ${key}: ${err instanceof Error ? err.message : String(err)}`,
        );
      }
    }
    return photos;
  }

  /**
   * Run loaded user photos through Gemini vision for safe appearance presets.
   * Never throws: any failure logs and yields null.
   */
  private async analyzePhotos(
    photos: LoadedPhoto[],
  ): Promise<{ profile: GeminiAppearanceProfile | null; reason: string | null } | null> {
    if (!this.geminiService.isConfigured || !photos.length) return null;

    try {
      const analysis = await this.geminiService.analyzeAppearancePhotos(
        photos.map((p) => ({ mimeType: p.mimeType, base64: p.base64 })),
      );
      if (!analysis) return null;

      if (!analysis.ok) {
        return { profile: null, reason: analysis.reason };
      }

      this.logger.log(
        `Gemini appearance analysis applied (${Object.keys(analysis.profile).join(', ')})`,
      );
      return { profile: analysis.profile, reason: null };
    } catch (err) {
      this.logger.warn(
        `Photo analysis skipped: ${err instanceof Error ? err.message : String(err)}`,
      );
      return null;
    }
  }

  private sleep(ms: number): Promise<void> {
    return new Promise((resolve) => setTimeout(resolve, ms));
  }

  /** Stable local fallback palette; it is not inferred from the user's photos. */
  private defaultAppearance(inputFileKeys: string[]): AvatarAppearanceProfile {
    const seed = createHash('sha256')
      .update([...inputFileKeys].sort().join('|'))
      .digest();
    const outfitColors = ['#397BFF', '#7C4DFF', '#00897B', '#C2185B', '#D97706', '#334155'];
    const hairColors = ['#33251E', '#1F2937', '#563A28', '#5B3A29'];
    const skinTone = `TONE_0${(seed[0] % 6) + 1}`;
    return {
      outfit: {
        style: 'CASUAL',
        primaryColor: outfitColors[seed[1] % outfitColors.length],
        secondaryColor: '#34445E',
        shoes: 'SNEAKERS',
        accessory: 'NONE',
      },
      appearance: {
        hairStyle: ['SHORT', 'MEDIUM', 'CURLY'][seed[2] % 3],
        hairColor: hairColors[seed[3] % hairColors.length],
        eyeColor: '#466F9E',
        skinTone,
        bodyBuild: ['BUILD_SLIM', 'BUILD_AVERAGE', 'BUILD_ATHLETIC'][seed[4] % 3],
      },
      pose: { style: 'FRIENDLY' },
      background: { scene: 'STUDIO' },
    };
  }
}
