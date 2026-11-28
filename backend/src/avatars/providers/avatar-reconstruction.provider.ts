import { Injectable, Logger } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import * as fs from 'fs';
import * as path from 'path';
import { StorageService } from '../../storage/storage.service';

export interface ReconstructionResult {
  modelStorageKey: string;
  previewStorageKey: string;
  modelSize: number;
  previewSize: number;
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

  constructor(private readonly configService: ConfigService) {
    this.provider = this.configService.get<string>('AVATAR_RECON_PROVIDER', 'placeholder');
  }

  /**
   * Upload input photos to the reconstruction service.
   * Returns a provider job ID for tracking.
   */
  async uploadFiles(inputFileKeys: string[], _storageService: StorageService): Promise<string> {
    this.logger.log(`Uploading ${inputFileKeys.length} files to ${this.provider}`);

    // Free tier: nothing to upload anywhere — the photos already live in R2.
    // Real provider: send the input file URLs to the reconstruction API.
    const providerJobId = `local-job-${Date.now()}`;
    return providerJobId;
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
