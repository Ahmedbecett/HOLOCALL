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

/**
 * Abstract layer for 3D human reconstruction services.
 *
 * The built-in `parametric` provider emits a fresh, low-poly humanoid GLB
 * with a glTF skin, inverse-bind matrices and an idle clip. When Gemini is
 * configured, safe appearance attributes are derived from the user's own
 * consented photos; otherwise a deterministic local preset is used.
 *
 * This is real 3D geometry, not a personalized photorealistic face scan. A
 * likeness-grade reconstruction still requires a configured specialist
 * reconstruction provider and its credentials.
 */
@Injectable()
export class AvatarReconstructionProvider {
  private readonly logger = new Logger(AvatarReconstructionProvider.name);
  private readonly provider: string;

  constructor(
    private readonly configService: ConfigService,
    private readonly geminiService: GeminiService,
  ) {
    const configuredProvider = this.configService.get<string>(
      'AVATAR_RECON_PROVIDER',
      'parametric',
    );
    // Backward compatibility for deployments still carrying the old env value.
    this.provider = configuredProvider === 'placeholder' ? 'parametric' : configuredProvider;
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

    // The photo files remain private in the user's storage namespace. This
    // local generator does not copy them to another vendor.
    const providerJobId = `local-job-${Date.now()}`;

    // Optional vision analysis only chooses safe, whitelisted appearance
    // values. It does not create geometry or claim a photorealistic likeness.
    const analysis = await this.analyzePhotos(inputFileKeys, storageService);
    const appearance = analysis?.profile ?? this.defaultAppearance(inputFileKeys);
    const photoNotice =
      analysis?.reason ??
      (analysis
        ? null
        : this.geminiService.isConfigured
          ? 'Vision analysis was unavailable; generated avatar uses a local appearance preset.'
          : 'Vision analysis is not configured; generated avatar uses a local appearance preset.');

    return {
      providerJobId,
      appearance,
      appearanceSource: analysis?.profile ? 'photo-analysis' : 'local-preset',
      photoNotice,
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

  /** Generate a rigged parametric avatar and an appearance-matched preview. */
  async processAvatar(
    _providerJobId: string,
    appearance: GeminiAppearanceProfile | null,
  ): Promise<ReconstructionResult> {
    const profile: AvatarAppearanceProfile = appearance ?? this.defaultAppearance([]);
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

  /** Store the generated GLB and preview under the user's private keys. */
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

    await storageService.putObject(modelKey, glb, 'model/gltf-binary');
    await storageService.putObject(previewKey, preview, 'image/png');

    result.modelStorageKey = modelKey;
    result.previewStorageKey = previewKey;
    result.modelSize = glb.byteLength;
    result.previewSize = preview.byteLength;

    this.logger.log(`Personalized parametric avatar stored: ${modelKey} (${glb.byteLength} bytes)`);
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
