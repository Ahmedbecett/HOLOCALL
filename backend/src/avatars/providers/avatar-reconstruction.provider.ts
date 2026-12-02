import { Injectable, Logger } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import * as fs from 'fs';
import * as path from 'path';
import { StorageService } from '../../storage/storage.service';
import { GeminiService, GeminiAppearanceProfile } from '../../ai/gemini.service';

export interface ReconstructionResult {
  modelStorageKey: string;
  previewStorageKey: string;
  modelSize: number;
  previewSize: number;
}

export interface ProviderUploadResult {
  providerJobId: string;
  /**
   * AI-derived appearance (Gemini vision over the user's own photos).
   * null when Gemini is unconfigured, unreachable, or the photos were
   * rejected — in every case the pipeline continues with the default look.
   */
  appearance: GeminiAppearanceProfile | null;
  /** Non-null when the photos were analyzed but unusable (quality gate). */
  photoNotice: string | null;
}

/**
 * Abstract layer for 3D human reconstruction services.
 *
 * TODAY (free tier): the `placeholder` provider completes every job with the
 * bundled default humanoid (backend/assets/default_avatar.glb) so the whole
 * app works end-to-end at zero cost — calls render a real 3D human.
 *
 * LATER (when AI keys are provided): set AVATAR_RECON_PROVIDER=<real> and
 * implement the three methods below against the chosen API; nothing else in
 * the pipeline changes (queue, statuses, storage, notifications stay as-is).
 */
@Injectable()
export class AvatarReconstructionProvider {
  private readonly logger = new Logger(AvatarReconstructionProvider.name);
  private readonly provider: string;

  constructor(
    private readonly configService: ConfigService,
    private readonly geminiService: GeminiService,
  ) {
    this.provider = this.configService.get<string>('AVATAR_RECON_PROVIDER', 'placeholder');
  }

  /**
   * Upload input photos to the reconstruction service.
   * Returns a provider job ID plus the AI-derived appearance profile.
   */
  async uploadFiles(
    inputFileKeys: string[],
    storageService: StorageService,
  ): Promise<ProviderUploadResult> {
    this.logger.log(`Uploading ${inputFileKeys.length} files to ${this.provider}`);

    // Free tier: nothing to upload anywhere — the photos already live in Supabase Storage.
    // Real provider: send the input file URLs to the reconstruction API.
    const providerJobId = `local-job-${Date.now()}`;

    // AI appearance analysis (Gemini, optional). The user's own consented
    // photos are inspected so their digital human resembles them.
    const appearance = await this.analyzePhotos(inputFileKeys, storageService);

    return {
      providerJobId,
      appearance: appearance?.profile ?? null,
      photoNotice: appearance?.reason ?? null,
    };
  }

  /**
   * Download up to 4 of the user's photos and run them through Gemini.
   * Never throws: any failure logs and yields { profile: null, reason: null }.
   */
  private async analyzePhotos(
    inputFileKeys: string[],
    storageService: StorageService,
  ): Promise<{ profile: GeminiAppearanceProfile | null; reason: string | null } | null> {
    if (!this.geminiService.isConfigured) return null;
    if (!inputFileKeys.length) return null;

    try {
      const photos: { mimeType: string; base64: string }[] = [];
      for (const key of inputFileKeys.slice(0, 4)) {
        const { body, contentType } = await storageService.getObject(key);
        if (!body.byteLength) continue;
        photos.push({
          mimeType: contentType || 'image/jpeg',
          base64: body.toString('base64'),
        });
      }

      if (!photos.length) return null;

      const analysis = await this.geminiService.analyzeAppearancePhotos(photos);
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

  /**
   * Poll the reconstruction service until completion.
   */
  async processAvatar(_providerJobId: string): Promise<ReconstructionResult> {
    // Free tier: the default avatar is applied in downloadResult().
    // Real provider: poll the API until the reconstructed GLB is ready.
    return {
      modelStorageKey: '',
      previewStorageKey: '',
      modelSize: 0,
      previewSize: 0,
    };
  }

  /**
   * Free tier: store the bundled default humanoid (GLB + branded preview)
   * under the user's keys so every user gets a working avatar instantly.
   */
  async downloadResult(
    result: ReconstructionResult,
    modelKey: string,
    previewKey: string,
    storageService: StorageService,
  ): Promise<void> {
    const assetsDir = path.join(process.cwd(), 'assets');
    const glbPath = path.join(assetsDir, 'default_avatar.glb');
    const previewPath = path.join(assetsDir, 'default_avatar_preview.png');

    const glb = fs.readFileSync(glbPath);
    const preview = fs.readFileSync(previewPath);

    await storageService.putObject(modelKey, glb, 'model/gltf-binary');
    await storageService.putObject(previewKey, preview, 'image/png');

    result.modelStorageKey = modelKey;
    result.previewStorageKey = previewKey;
    result.modelSize = glb.byteLength;
    result.previewSize = preview.byteLength;

    this.logger.log(`Default avatar stored: ${modelKey} (${glb.byteLength} bytes) — free tier`);
  }
}
