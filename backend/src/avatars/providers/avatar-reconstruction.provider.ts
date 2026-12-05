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

export type SupportedReconstructionProvider =
  'parametric' | 'tripo' | 'meshy' | 'hunyuan3d' | 'trellis' | 'http';

export interface ReconstructionResult {
  modelStorageKey: string;
  previewStorageKey: string;
  modelSize: number;
  previewSize: number;
  modelBuffer?: Buffer;
  previewBuffer?: Buffer;
  /** Which provider actually generated the GLB binary. */
  sourceProvider?: SupportedReconstructionProvider;
  /** True only when a parametric fallback was used instead of an external 3D model. */
  isFallback?: boolean;
  /** True when the GLB includes a skeletal rig (set/updated by AvatarRiggingService). */
  rigged?: boolean;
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

export interface ReconstructionUsageStats {
  activeProvider: SupportedReconstructionProvider;
  externalConfigured: boolean;
  fallbackToParametric: boolean;
  jobsLastHour: number;
  maxJobsPerHour: number;
}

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

export interface DirectPhotoInput {
  mimeType: string;
  base64: string;
  buffer: Buffer;
}

interface LoadedPhoto {
  mimeType: string;
  base64: string;
  buffer: Buffer;
}

/**
 * Multi-provider 3D human reconstruction layer behind Bull (`avatar-reconstruction`).
 *
 * Selected via `AVATAR_RECON_PROVIDER` without changing the Android UI, call flow,
 * Bull queue, or API contracts:
 *  - `tripo`:      Tripo3D v2 OpenAPI (`image_to_model` for 1 photo, `multiview_to_model`
 *                  for 2–4 photos) via `AVATAR_RECON_API_KEY`.
 *  - `hunyuan3d`:  Self-hosted Tencent Hunyuan3D-2 GPU server (`AVATAR_RECON_HUNYUAN_URL`
 *                  or `AVATAR_RECON_API_URL`). Note: community license excludes EU/UK/KR.
 *  - `trellis`:    Self-hosted Microsoft TRELLIS GPU server (MIT license, worldwide commercial
 *                  safe) via `AVATAR_RECON_TRELLIS_URL` or `AVATAR_RECON_API_URL`.
 *  - `meshy`:      Meshy Image-to-3D / Multi-Image-to-3D REST API (`AVATAR_RECON_API_KEY`).
 *  - `http`:       Generic specialist 3D reconstruction HTTP microservice (`AVATAR_RECON_API_URL`).
 *  - `parametric`: Built-in local parametric GLB (default when no external provider is set).
 *
 * Honesty & cost invariants:
 *  - External keys stay strictly in server env vars — never exposed to Android/web clients.
 *  - When `AVATAR_RECON_FALLBACK_TO_PARAMETRIC` is false (default), provider failures fail
 *    the job cleanly with a structured errorCode instead of fabricating a fake 3D likeness.
 *  - Sliding-window hourly quota (`AVATAR_RECON_MAX_JOBS_PER_HOUR`) prevents runaway API/GPU spend.
 *  - Input photos are read only from `uploads/<userId>/...` and outputs stored under `avatars/<userId>/...`.
 */
@Injectable()
export class AvatarReconstructionProvider {
  private readonly logger = new Logger(AvatarReconstructionProvider.name);
  private readonly provider: SupportedReconstructionProvider;
  private readonly apiKey: string | undefined;
  private readonly apiUrl: string | undefined;
  private readonly hunyuanUrl: string | undefined;
  private readonly trellisUrl: string | undefined;
  private readonly pollTimeoutMs: number;
  private readonly pollIntervalMs: number;
  private readonly maxJobsPerHour: number;
  private readonly maxModelBytes: number;
  private readonly fallbackToParametric: boolean;

  /** Sliding-window timestamps (ms) of external provider jobs to cap vendor/GPU spend. */
  private readonly recentExternalJobTimestamps: number[] = [];

  /** Ephemeral in-memory buffer cache for synchronous GPU workers (hunyuan3d / trellis). */
  private readonly synchronousModelCache = new Map<string, Buffer>();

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
    this.hunyuanUrl =
      this.configService.get<string>('AVATAR_RECON_HUNYUAN_URL')?.trim().replace(/\/+$/, '') ||
      undefined;
    this.trellisUrl =
      this.configService.get<string>('AVATAR_RECON_TRELLIS_URL')?.trim().replace(/\/+$/, '') ||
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

  /** Operational telemetry for admin dashboard & GPU/credit cost monitoring (no secrets). */
  getUsageStats(): ReconstructionUsageStats {
    this.pruneQuotaWindow();
    return {
      activeProvider: this.provider,
      externalConfigured: this.isExternalProviderConfigured(),
      fallbackToParametric: this.fallbackToParametric,
      jobsLastHour: this.recentExternalJobTimestamps.length,
      maxJobsPerHour: this.maxJobsPerHour,
    };
  }

  /**
   * Serverless direct submission (zero Redis / zero S3 required):
   * Uploads 1-4 real photos directly to the configured 3D provider (Tripo3D v2,
   * TRELLIS, Hunyuan3D-2, Meshy, HTTP) and returns the provider job ID immediately.
   * Never fabricates a fallback model when `AVATAR_RECON_FALLBACK_TO_PARAMETRIC=false`.
   */
  async submitPhotosDirect(photos: DirectPhotoInput[]): Promise<{ providerJobId: string }> {
    if (!photos.length) {
      throw new AvatarReconstructionError(
        'NO_INPUT_PHOTOS',
        'At least one real photo is required for 3D reconstruction.',
        false,
      );
    }

    if (this.provider === 'parametric') {
      return { providerJobId: `local-job-${Date.now()}` };
    }

    this.enforceExternalQuota();
    try {
      const providerJobId = await this.submitExternalJob(photos, null);
      this.recentExternalJobTimestamps.push(Date.now());
      return { providerJobId };
    } catch (error) {
      throw this.wrapProviderError(error);
    }
  }

  /**
   * Single non-blocking status check for serverless polling (`GET /avatars/jobs/:id`).
   * Does not sleep or loop — safe inside short-lived serverless invocations.
   */
  async checkExternalJobOnce(providerJobId: string): Promise<{
    state: 'PENDING' | 'SUCCEEDED' | 'FAILED';
    modelUrl?: string;
    previewUrl?: string;
    error?: string;
    synchronousModelBuffer?: Buffer;
  }> {
    if (this.synchronousModelCache.has(providerJobId)) {
      const buf = this.synchronousModelCache.get(providerJobId)!;
      this.synchronousModelCache.delete(providerJobId);
      this.assertValidGlb(buf);
      return { state: 'SUCCEEDED', synchronousModelBuffer: buf };
    }

    try {
      return await this.fetchExternalJobStatus(providerJobId);
    } catch (error) {
      const wrapped = this.wrapProviderError(error);
      return { state: 'FAILED', error: `${wrapped.code}: ${wrapped.message}` };
    }
  }

  /** Downloads and validates a GLB binary from a provider CDN URL. */
  async downloadValidatedModel(url: string): Promise<Buffer> {
    const buf = await this.downloadBinary(url, 'model');
    this.assertValidGlb(buf);
    return buf;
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

    const photos = await this.loadPhotos(inputFileKeys, storageService);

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
      return this.generateParametricResult(profile, providerJobId.startsWith('local-fallback-'));
    }

    // Synchronous GPU worker path (Hunyuan3D-2 / TRELLIS returned GLB directly on /generate)
    if (this.synchronousModelCache.has(providerJobId)) {
      const modelBuffer = this.synchronousModelCache.get(providerJobId)!;
      this.synchronousModelCache.delete(providerJobId);
      this.assertValidGlb(modelBuffer);
      const previewBuffer = await createAvatarPreviewPng(profile);
      return {
        modelStorageKey: '',
        previewStorageKey: '',
        modelSize: modelBuffer.byteLength,
        previewSize: previewBuffer.byteLength,
        modelBuffer,
        previewBuffer,
        sourceProvider: this.provider,
        isFallback: false,
      };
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
        sourceProvider: this.provider,
        isFallback: false,
      };
    } catch (error) {
      if (this.fallbackToParametric) {
        const reason = error instanceof Error ? error.message : String(error);
        this.logger.warn(
          `External provider '${this.provider}' failed during processing (${reason}); falling back to parametric avatar`,
        );
        return this.generateParametricResult(profile, true);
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
      `Avatar stored (${result.sourceProvider ?? this.provider}, rigged=${Boolean(result.rigged)}, fallback=${Boolean(result.isFallback)}): ${modelKey} (${glb.byteLength} bytes, preview ${preview.byteLength} bytes)`,
    );
  }

  // ------------------------------------------------------------------
  // External Provider Adapters
  // (Tripo3D v2 / Tencent Hunyuan3D-2 / Microsoft TRELLIS / Meshy / HTTP)
  // ------------------------------------------------------------------

  private async submitExternalJob(
    photos: LoadedPhoto[],
    appearance: GeminiAppearanceProfile | null,
  ): Promise<string> {
    switch (this.provider) {
      case 'tripo':
        return this.submitTripoJob(photos);
      case 'meshy':
        return this.submitMeshyJob(photos);
      case 'hunyuan3d':
        return this.submitOpenSourceGpuJob('hunyuan3d', photos);
      case 'trellis':
        return this.submitOpenSourceGpuJob('trellis', photos);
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
      case 'tripo':
        return this.pollTripoJob(providerJobId);
      case 'meshy':
        return this.pollMeshyJob(providerJobId);
      case 'hunyuan3d':
        return this.pollOpenSourceGpuJob('hunyuan3d', providerJobId);
      case 'trellis':
        return this.pollOpenSourceGpuJob('trellis', providerJobId);
      case 'http':
        return this.pollGenericHttpJob(providerJobId);
      default:
        return { state: 'FAILED', error: 'Unsupported provider state' };
    }
  }

  // ---- Tripo3D OpenAPI v2 (image_to_model + multiview_to_model) ------

  private tripoBaseUrl(): string {
    return this.apiUrl || 'https://api.tripo3d.ai/v2/openapi';
  }

  private requireApiKey(providerName: string): string {
    if (!this.apiKey || this.apiKey.startsWith('REPLACE_WITH_')) {
      throw new AvatarReconstructionError(
        'PROVIDER_NOT_CONFIGURED',
        `3D reconstruction provider '${providerName}' requires a valid AVATAR_RECON_API_KEY in server environment.`,
        false,
      );
    }
    return this.apiKey;
  }

  private async uploadTripoPhoto(photo: LoadedPhoto, key: string, idx: number) {
    const ext = photo.mimeType.includes('png') ? 'png' : 'jpeg';
    const form = new FormData();
    form.append(
      'file',
      new Blob([new Uint8Array(photo.buffer)], { type: photo.mimeType }),
      `view_${idx}.${ext}`,
    );

    const uploadRes = await this.fetchJson<{
      code?: number;
      message?: string;
      data?: { image_token?: string };
    }>(`${this.tripoBaseUrl()}/upload`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${key}` },
      body: form,
    });

    this.assertTripoResponseOk(uploadRes);
    const imageToken = uploadRes.data?.image_token;
    if (!imageToken) {
      throw new AvatarReconstructionError(
        'PROVIDER_BAD_RESPONSE',
        'Tripo3D upload did not return an image_token.',
        true,
      );
    }
    return { type: ext, file_token: imageToken };
  }

  private async submitTripoJob(photos: LoadedPhoto[]): Promise<string> {
    const key = this.requireApiKey('tripo');
    const selected = photos.slice(0, 4);

    // Upload 1..4 user photos to Tripo3D (server-to-server only).
    const uploadedTokens = await Promise.all(
      selected.map((photo, idx) => this.uploadTripoPhoto(photo, key, idx)),
    );

    // Use Tripo3D v2 multiview_to_model when multiple angles are provided
    // (front, left, back, right) for markedly stronger full-body/head likeness.
    const taskPayload =
      uploadedTokens.length > 1
        ? {
            type: 'multiview_to_model',
            files: uploadedTokens,
            texture: true,
            pbr: true,
            face_limit: 30000,
          }
        : {
            type: 'image_to_model',
            file: uploadedTokens[0],
            texture: true,
            pbr: true,
            face_limit: 30000,
          };

    const taskRes = await this.fetchJson<{
      code?: number;
      message?: string;
      data?: { task_id?: string };
    }>(`${this.tripoBaseUrl()}/task`, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${key}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify(taskPayload),
    });

    this.assertTripoResponseOk(taskRes);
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
      code?: number;
      message?: string;
      data?: {
        status?: string;
        output?: { model?: string; pbr_model?: string; rendered_image?: string };
      };
    }>(`${this.tripoBaseUrl()}/task/${encodeURIComponent(taskId)}`, {
      method: 'GET',
      headers: { Authorization: `Bearer ${key}` },
    });

    this.assertTripoResponseOk(res);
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

  private assertTripoResponseOk(res: { code?: number; message?: string }): void {
    if (typeof res.code !== 'number' || res.code === 0) return;
    const msg = res.message || `Tripo3D error code ${res.code}`;
    if (res.code === 2010 || /credit|balance|quota/i.test(msg)) {
      throw new AvatarReconstructionError(
        'PROVIDER_INSUFFICIENT_CREDITS',
        'Tripo3D account credits exhausted. Please top up or switch AVATAR_RECON_PROVIDER.',
        false,
      );
    }
    throw new AvatarReconstructionError('PROVIDER_REQUEST_FAILED', `Tripo3D: ${msg}`, false);
  }

  // ---- Open-Source GPU Adapters: Tencent Hunyuan3D-2 & Microsoft TRELLIS ----

  private openSourceGpuBaseUrl(engine: 'hunyuan3d' | 'trellis'): string {
    const url =
      engine === 'hunyuan3d' ? this.hunyuanUrl || this.apiUrl : this.trellisUrl || this.apiUrl;
    if (!url) {
      const envName =
        engine === 'hunyuan3d' ? 'AVATAR_RECON_HUNYUAN_URL' : 'AVATAR_RECON_TRELLIS_URL';
      throw new AvatarReconstructionError(
        'PROVIDER_NOT_CONFIGURED',
        `Self-hosted GPU provider '${engine}' requires ${envName} (or AVATAR_RECON_API_URL).`,
        false,
      );
    }
    return url;
  }

  /**
   * Submits user photos to a self-hosted Hunyuan3D-2 or TRELLIS GPU worker.
   * Supports BOTH:
   *  - Synchronous binary GLB response (`Content-Type: model/gltf-binary` or `application/octet-stream`,
   *    matching Tencent Hunyuan3D-2's official `api_server.py` `/generate` endpoint), AND
   *  - Asynchronous JSON job response (`{ jobId | uid }`, polled via `GET /status/{id}`).
   */
  private async submitOpenSourceGpuJob(
    engine: 'hunyuan3d' | 'trellis',
    photos: LoadedPhoto[],
  ): Promise<string> {
    const base = this.openSourceGpuBaseUrl(engine);
    const headers: Record<string, string> = { 'Content-Type': 'application/json' };
    if (this.apiKey && !this.apiKey.startsWith('REPLACE_WITH_')) {
      headers.Authorization = `Bearer ${this.apiKey}`;
    }

    const body = JSON.stringify({
      engine,
      image: photos[0].base64,
      images: photos.slice(0, 4).map((p) => p.base64),
      texture: true,
      type: 'glb',
      face_count: 30000,
    });

    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), Math.min(this.pollTimeoutMs, 180_000));
    const response = await fetch(`${base}/generate`, {
      method: 'POST',
      headers,
      body,
      signal: controller.signal,
    }).finally(() => clearTimeout(timer));

    if (!response.ok) {
      const snippet = (await response.text().catch(() => '')).slice(0, 200);
      if (response.status === 401 || response.status === 403) {
        throw new AvatarReconstructionError(
          'PROVIDER_AUTH_FAILED',
          `GPU worker (${engine}) rejected credentials (HTTP ${response.status}).`,
          false,
        );
      }
      throw new AvatarReconstructionError(
        response.status >= 500 ? 'PROVIDER_UPSTREAM_ERROR' : 'PROVIDER_REQUEST_FAILED',
        `GPU worker (${engine}) HTTP ${response.status}: ${snippet || 'generation failed'}`,
        response.status >= 500 || response.status === 429,
      );
    }

    const contentType = (response.headers.get('content-type') || '').toLowerCase();
    if (contentType.includes('application/json')) {
      const json = (await response.json()) as { jobId?: string; uid?: string; id?: string };
      const id = json.jobId || json.uid || json.id;
      if (!id) {
        throw new AvatarReconstructionError(
          'PROVIDER_BAD_RESPONSE',
          `GPU worker (${engine}) JSON response missing jobId/uid.`,
          true,
        );
      }
      return `${engine}:${id}`;
    }

    // Direct GLB binary stream (Hunyuan3D-2 / TRELLIS synchronous worker)
    const glb = Buffer.from(await response.arrayBuffer());
    this.assertValidGlb(glb);
    const syncJobId = `${engine}-sync:${Date.now()}`;
    this.synchronousModelCache.set(syncJobId, glb);
    return syncJobId;
  }

  private async pollOpenSourceGpuJob(
    engine: 'hunyuan3d' | 'trellis',
    providerJobId: string,
  ): Promise<{
    state: 'PENDING' | 'SUCCEEDED' | 'FAILED';
    modelUrl?: string;
    previewUrl?: string;
    error?: string;
  }> {
    const base = this.openSourceGpuBaseUrl(engine);
    const jobId = providerJobId.replace(new RegExp(`^${engine}:`), '');
    const headers: Record<string, string> = {};
    if (this.apiKey && !this.apiKey.startsWith('REPLACE_WITH_')) {
      headers.Authorization = `Bearer ${this.apiKey}`;
    }

    const res = await this.fetchJson<{
      status?: string;
      modelUrl?: string;
      model_url?: string;
      previewUrl?: string;
      error?: string;
    }>(`${base}/status/${encodeURIComponent(jobId)}`, { method: 'GET', headers });

    const st = (res.status || '').toUpperCase();
    if (st === 'SUCCEEDED' || st === 'COMPLETED' || st === 'DONE') {
      const modelUrl = res.modelUrl || res.model_url;
      if (!modelUrl) {
        return { state: 'FAILED', error: `GPU worker (${engine}) completed without modelUrl.` };
      }
      return { state: 'SUCCEEDED', modelUrl, previewUrl: res.previewUrl };
    }
    if (st === 'FAILED' || st === 'ERROR') {
      return { state: 'FAILED', error: res.error || `GPU worker (${engine}) failed.` };
    }
    return { state: 'PENDING' };
  }

  // ---- Meshy API v1 (image-to-3d / multi-image-to-3d) ----------------

  private meshyBaseUrl(): string {
    return this.apiUrl || 'https://api.meshy.ai/openapi/v1';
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

  // ---- Generic HTTP specialist provider ------------------------------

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
    if (this.apiKey && !this.apiKey.startsWith('REPLACE_WITH_')) {
      headers.Authorization = `Bearer ${this.apiKey}`;
    }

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
    if (this.apiKey && !this.apiKey.startsWith('REPLACE_WITH_')) {
      headers.Authorization = `Bearer ${this.apiKey}`;
    }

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
    if (
      raw === 'tripo' ||
      raw === 'meshy' ||
      raw === 'hunyuan3d' ||
      raw === 'trellis' ||
      raw === 'http'
    ) {
      return raw;
    }
    this.logger.warn(`Unknown AVATAR_RECON_PROVIDER='${raw}' — defaulting safely to 'parametric'`);
    return 'parametric';
  }

  private isExternalProviderConfigured(): boolean {
    switch (this.provider) {
      case 'tripo':
      case 'meshy':
        return Boolean(this.apiKey && !this.apiKey.startsWith('REPLACE_WITH_'));
      case 'hunyuan3d':
        return Boolean(this.hunyuanUrl || this.apiUrl);
      case 'trellis':
        return Boolean(this.trellisUrl || this.apiUrl);
      case 'http':
        return Boolean(this.apiUrl);
      default:
        return false;
    }
  }

  private pruneQuotaWindow(): void {
    const cutoff = Date.now() - 60 * 60 * 1000;
    while (
      this.recentExternalJobTimestamps.length &&
      this.recentExternalJobTimestamps[0] < cutoff
    ) {
      this.recentExternalJobTimestamps.shift();
    }
  }

  private enforceExternalQuota(): void {
    this.pruneQuotaWindow();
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
        if (status === 402) {
          throw new AvatarReconstructionError(
            'PROVIDER_INSUFFICIENT_CREDITS',
            `3D provider (${this.provider}) reports insufficient balance/credits (HTTP 402).`,
            false,
          );
        }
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
    isFallback: boolean,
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
      sourceProvider: 'parametric',
      isFallback,
      rigged: true,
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
