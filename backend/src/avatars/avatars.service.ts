import {
  Injectable,
  NotFoundException,
  BadRequestException,
  ForbiddenException,
  Logger,
  ServiceUnavailableException,
  BadGatewayException,
} from '@nestjs/common';
import { InjectQueue } from '@nestjs/bull';
import { Queue } from 'bull';
import { ConfigService } from '@nestjs/config';
import { Prisma } from '@prisma/client';
import { PrismaService } from '../common/prisma/prisma.service';
import { StorageService } from '../storage/storage.service';
import { GeminiService } from '../ai/gemini.service';
import {
  AvatarReconstructionError,
  AvatarReconstructionProvider,
  DirectPhotoInput,
} from './providers/avatar-reconstruction.provider';
import { AvatarRiggingService } from './rigging/avatar-rigging.service';
import { CreateAvatarJobDto } from './dto/create-avatar-job.dto';
import { UpdateAvatarCustomizationDto } from './dto/update-avatar-customization.dto';

const MAX_DIRECT_PHOTO_BYTES = 3_500_000; // 3.5 MB per photo (under Vercel cap)
const MAX_DB_GLB_BYTES = 12_000_000; // 12 MB max cached directly in Postgres media table

@Injectable()
export class AvatarsService {
  private readonly logger = new Logger(AvatarsService.name);

  constructor(
    private readonly prisma: PrismaService,
    private readonly storageService: StorageService,
    private readonly configService: ConfigService,
    private readonly geminiService: GeminiService,
    private readonly reconstructionProvider: AvatarReconstructionProvider,
    private readonly riggingService: AvatarRiggingService,
    @InjectQueue('avatar-reconstruction') private readonly avatarQueue: Queue,
  ) {}

  /**
   * True when running serverless without a live Redis worker (e.g. Vercel),
   * allowing Tripo3D / GPU reconstruction to run directly over Postgres with
   * zero Redis and zero S3 required.
   */
  private isDirectServerlessMode(dto?: CreateAvatarJobDto): boolean {
    if (dto?.photosBase64 && dto.photosBase64.length > 0) return true;
    if (dto?.inputFileKeys?.some((k) => k.startsWith('media:'))) return true;
    const redisHost = (this.configService.get<string>('REDIS_HOST') || '').trim();
    const isVercel = Boolean(process.env.VERCEL);
    if (isVercel && (!redisHost || redisHost === 'localhost' || redisHost === '127.0.0.1')) {
      return true;
    }
    if (!this.storageService.isConfigured) return true;
    return false;
  }

  async getMyAvatar(userId: string) {
    const avatar = await this.prisma.avatar.findUnique({
      where: { userId },
      include: { assets: true },
    });

    if (!avatar) return null;

    // Explicit AI-provenance label for the client UI (transparency duty).
    return {
      ...avatar,
      aiGenerated: true,
      consentOnFile: Boolean(avatar.consentVersion),
    };
  }

  async getAvatarByUserId(userId: string) {
    const avatar = await this.prisma.avatar.findUnique({
      where: { userId },
      select: {
        previewStorageKey: true,
        modelStorageKey: true,
        qualityLevel: true,
        processingStatus: true,
        isTemporary: true,
      },
    });

    return avatar;
  }

  async createJob(userId: string, dto: CreateAvatarJobDto) {
    const configuredProvider = this.configService.get<string>(
      'AVATAR_RECON_PROVIDER',
      'parametric',
    );
    const provider = configuredProvider === 'placeholder' ? 'parametric' : configuredProvider;

    const inputKeys = dto.inputFileKeys ?? [];
    const directPhotosRaw = dto.photosBase64 ?? [];

    // Validate input photos (either storage/media keys OR direct base64 photos)
    if (inputKeys.length === 0 && directPhotosRaw.length === 0) {
      throw new BadRequestException(
        'At least one input photo (inputFileKeys or photosBase64) is required',
      );
    }

    // Photo/consent policy: the user must confirm they own the photos AND
    // that the person depicted approved creating this avatar.
    if (dto.consentConfirmed !== true) {
      throw new BadRequestException(
        'consentConfirmed must be true: photos must be yours and the depicted person must consent',
      );
    }

    if (!dto.consentVersion || typeof dto.consentVersion !== 'string') {
      throw new BadRequestException(
        'consentVersion is required (version of the consent agreement accepted)',
      );
    }

    // Validate key ownership for non-media S3 keys
    const userPrefix = `uploads/${userId}/`;
    const foreignKeys = inputKeys.filter(
      (k) => !k.startsWith('media:') && !k.startsWith(userPrefix),
    );
    if (foreignKeys.length > 0) {
      throw new ForbiddenException('Input files must be uploaded by the same user');
    }

    const qualityLevel = dto.qualityLevel || 'MEDIUM';

    // Ensure Avatar row exists with consent recorded
    await this.prisma.avatar.upsert({
      where: { userId },
      create: {
        userId,
        processingStatus: 'PENDING',
        consentVersion: dto.consentVersion,
      },
      update: {
        processingStatus: 'PENDING',
        consentVersion: dto.consentVersion,
      },
    });

    // Serverless zero-Redis / zero-S3 direct path (runs directly on Vercel)
    if (this.isDirectServerlessMode(dto)) {
      return this.createDirectServerlessJob(
        userId,
        provider,
        qualityLevel,
        inputKeys,
        directPhotosRaw,
      );
    }

    // Traditional Redis/Bull worker path (when Redis + S3 are configured)
    const job = await this.prisma.avatarJob.create({
      data: {
        userId,
        provider,
        jobStatus: 'PENDING',
        inputFiles: inputKeys,
      },
    });

    await this.avatarQueue.add(
      'reconstruct',
      {
        jobId: job.id,
        userId,
        inputFileKeys: inputKeys,
        provider,
        qualityLevel,
      },
      {
        attempts: 3,
        backoff: { type: 'exponential', delay: 2000 },
      },
    );

    this.logger.log(`Avatar reconstruction job created: ${job.id} for user: ${userId}`);

    return job;
  }

  /**
   * Direct serverless reconstruction (zero Redis / zero S3):
   * Uploads real photos directly to Tripo3D (or active provider), persists
   * `providerJobId` in Postgres, and returns immediately (~2s).
   * Subsequent `GET /avatars/jobs/:id` polls advance mesh -> rigging -> cached GLB.
   */
  private async createDirectServerlessJob(
    userId: string,
    provider: string,
    qualityLevel: 'LOW' | 'MEDIUM' | 'HIGH',
    inputKeys: string[],
    directPhotosRaw: string[],
  ) {
    const photos = await this.resolveDirectPhotos(userId, inputKeys, directPhotosRaw);
    if (photos.length === 0) {
      throw new BadRequestException('No valid JPEG/PNG photos found to reconstruct');
    }

    const job = await this.prisma.avatarJob.create({
      data: {
        userId,
        provider,
        jobStatus: 'UPLOADING',
        inputFiles: inputKeys.length > 0 ? inputKeys : [`direct:${photos.length}_photos`],
        startedAt: new Date(),
      },
    });

    try {
      const { providerJobId } = await this.reconstructionProvider.submitPhotosDirect(photos);

      const updated = await this.prisma.avatarJob.update({
        where: { id: job.id },
        data: {
          providerJobId,
          jobStatus: 'PROCESSING',
        },
      });

      await this.prisma.avatar.update({
        where: { userId },
        data: { processingStatus: 'PROCESSING', qualityLevel },
      });

      // If a synchronous GPU worker returned GLB immediately, finalize now
      if (providerJobId.includes('-sync:')) {
        return this.advanceDirectJob(updated);
      }

      this.logger.log(
        `Serverless 3D reconstruction submitted (${provider}): job=${job.id} providerJobId=${providerJobId}`,
      );
      return updated;
    } catch (error) {
      const code =
        error instanceof AvatarReconstructionError ? error.code : 'PROVIDER_SUBMISSION_FAILED';
      const message = error instanceof Error ? error.message : String(error);

      await this.prisma.avatarJob.update({
        where: { id: job.id },
        data: {
          jobStatus: 'FAILED',
          errorCode: code,
          errorMessage: message,
        },
      });
      await this.prisma.avatar.update({
        where: { userId },
        data: { processingStatus: 'FAILED' },
      });

      throw new BadGatewayException({ code, message });
    }
  }

  private async resolveDirectPhotos(
    userId: string,
    inputKeys: string[],
    directPhotosRaw: string[],
  ): Promise<DirectPhotoInput[]> {
    const photos: DirectPhotoInput[] = [];

    for (const raw of directPhotosRaw.slice(0, 4)) {
      const trimmed = raw.trim();
      const match = /^data:(image\/(?:jpeg|jpg|png|webp));base64,(.+)$/i.exec(trimmed);
      const mimeType = match
        ? match[1].toLowerCase().replace('image/jpg', 'image/jpeg')
        : 'image/jpeg';
      const base64 = match ? match[2] : trimmed;
      const buffer = Buffer.from(base64, 'base64');
      if (buffer.byteLength < 64 || buffer.byteLength > MAX_DIRECT_PHOTO_BYTES) {
        throw new BadRequestException(
          `Each photo must be between 64 bytes and ${MAX_DIRECT_PHOTO_BYTES} bytes`,
        );
      }
      photos.push({ mimeType, base64: buffer.toString('base64'), buffer });
    }

    for (const key of inputKeys.slice(0, 4 - photos.length)) {
      if (key.startsWith('media:')) {
        const mediaId = key.slice('media:'.length);
        const row = await this.prisma.media.findUnique({ where: { id: mediaId } });
        if (!row) throw new NotFoundException(`Media photo not found: ${mediaId}`);
        if (row.ownerId !== userId) {
          throw new ForbiddenException('Input media must belong to the current user');
        }
        const buffer = Buffer.from(row.data);
        photos.push({
          mimeType: row.mime || 'image/jpeg',
          base64: buffer.toString('base64'),
          buffer,
        });
      } else if (this.storageService.isConfigured) {
        const { body, contentType } = await this.storageService.getObject(key);
        if (body.byteLength > 0) {
          photos.push({
            mimeType: contentType || 'image/jpeg',
            base64: body.toString('base64'),
            buffer: body,
          });
        }
      }
    }

    return photos;
  }

  async getJobStatus(jobId: string, userId: string) {
    const job = await this.prisma.avatarJob.findUnique({
      where: { id: jobId },
    });

    if (!job) {
      throw new NotFoundException('Avatar job not found');
    }

    if (job.userId !== userId) {
      throw new ForbiddenException('Not authorized to view this job');
    }

    if (
      (job.jobStatus === 'PROCESSING' || job.jobStatus === 'RIGGING') &&
      job.providerJobId &&
      this.isDirectServerlessMode()
    ) {
      return this.advanceDirectJob(job);
    }

    return job;
  }

  /**
   * Advances a serverless 3D reconstruction job by one non-blocking poll step
   * (mesh generation -> optional Tripo rigging -> DB-cached GLB / signed URL).
   */
  private async advanceDirectJob(job: {
    id: string;
    userId: string;
    provider: string;
    providerJobId: string | null;
    jobStatus: string;
  }) {
    const providerJobId = job.providerJobId;
    if (!providerJobId) return job;

    // Stage 2: Polling independent Tripo rigging task
    if (job.jobStatus === 'RIGGING' && providerJobId.startsWith('tripo-rig:')) {
      const rigStatus = await this.riggingService.checkTripoRigTaskOnce(providerJobId);
      if (rigStatus.state === 'PENDING') {
        return this.prisma.avatarJob.findUnique({ where: { id: job.id } });
      }
      if (rigStatus.state === 'SUCCEEDED' && rigStatus.modelUrl) {
        return this.finalizeDirectJob(job.id, job.userId, rigStatus.modelUrl, undefined, undefined);
      }
      // If rigging failed transiently, preserve the already-generated mesh URL if stored in outputKey
      const current = await this.prisma.avatarJob.findUnique({ where: { id: job.id } });
      if (current?.outputKey) {
        return this.finalizeDirectJob(job.id, job.userId, current.outputKey, undefined, undefined);
      }
      return this.failDirectJob(
        job.id,
        job.userId,
        'RIGGING_FAILED',
        rigStatus.error || 'Avatar rigging failed',
      );
    }

    // Stage 1: Polling primary 3D reconstruction task (Tripo3D / TRELLIS / Hunyuan3D / Meshy / HTTP)
    const status = await this.reconstructionProvider.checkExternalJobOnce(providerJobId);
    if (status.state === 'PENDING') {
      return this.prisma.avatarJob.findUnique({ where: { id: job.id } });
    }
    if (status.state === 'FAILED') {
      return this.failDirectJob(
        job.id,
        job.userId,
        'PROVIDER_FAILED',
        status.error || '3D reconstruction failed',
      );
    }

    // Mesh succeeded — kick off independent Tripo rigging if configured
    if (
      this.riggingService.activeProvider === 'tripo' &&
      providerJobId.startsWith('tripo:') &&
      status.modelUrl
    ) {
      const rigJobId = await this.riggingService.startTripoRigTask(providerJobId);
      if (rigJobId) {
        await this.prisma.avatar.update({
          where: { userId: job.userId },
          data: { processingStatus: 'RIGGING' },
        });
        return this.prisma.avatarJob.update({
          where: { id: job.id },
          data: {
            jobStatus: 'RIGGING',
            providerJobId: rigJobId,
            // Stash the unrigged model URL so transient rig failure never loses the mesh
            outputKey: status.modelUrl,
          },
        });
      }
    }

    return this.finalizeDirectJob(
      job.id,
      job.userId,
      status.modelUrl,
      status.previewUrl,
      status.synchronousModelBuffer,
    );
  }

  private async finalizeDirectJob(
    jobId: string,
    userId: string,
    modelUrl?: string,
    previewUrl?: string,
    syncBuffer?: Buffer,
  ) {
    try {
      let modelKey: string;
      let modelSize = 0;

      const glbBuffer =
        syncBuffer ??
        (modelUrl ? await this.reconstructionProvider.downloadValidatedModel(modelUrl) : undefined);

      if (!glbBuffer) {
        return this.failDirectJob(
          jobId,
          userId,
          'NO_MODEL_OUTPUT',
          'Provider returned no GLB model',
        );
      }
      modelSize = glbBuffer.byteLength;

      if (this.storageService.isConfigured) {
        modelKey = `avatars/${userId}/model_${Date.now()}.glb`;
        await this.storageService.putObject(modelKey, glbBuffer, 'model/gltf-binary');
      } else if (modelSize <= MAX_DB_GLB_BYTES) {
        // Store GLB directly in Postgres Media table (zero S3 required, permanent caching across calls!)
        const saved = await this.prisma.media.create({
          data: {
            ownerId: userId,
            kind: 'avatar_glb',
            mime: 'model/gltf-binary',
            size: modelSize,
            data: new Uint8Array(glbBuffer),
          },
          select: { id: true },
        });
        modelKey = `media:${saved.id}`;
      } else if (modelUrl) {
        modelKey = modelUrl;
      } else {
        return this.failDirectJob(
          jobId,
          userId,
          'MODEL_TOO_LARGE_WITHOUT_S3',
          `Model (${modelSize} bytes) exceeds DB cache cap (${MAX_DB_GLB_BYTES} bytes)`,
        );
      }

      const previewKey = previewUrl && previewUrl.startsWith('https://') ? previewUrl : undefined;

      const avatar = await this.prisma.avatar.update({
        where: { userId },
        data: {
          modelStorageKey: modelKey,
          ...(previewKey ? { previewStorageKey: previewKey } : {}),
          modelVersion: `v${Date.now()}`,
          processingStatus: 'COMPLETED',
        },
        select: { id: true },
      });

      await this.prisma.avatarAsset.create({
        data: {
          avatarId: avatar.id,
          assetType: 'MODEL_GLB',
          storageKey: modelKey,
          fileSize: modelSize,
        },
      });

      return this.prisma.avatarJob.update({
        where: { id: jobId },
        data: {
          jobStatus: 'COMPLETED',
          outputKey: modelKey,
          completedAt: new Date(),
        },
      });
    } catch (error) {
      return this.failDirectJob(
        jobId,
        userId,
        error instanceof AvatarReconstructionError ? error.code : 'FINALIZE_FAILED',
        error instanceof Error ? error.message : String(error),
      );
    }
  }

  private async failDirectJob(
    jobId: string,
    userId: string,
    errorCode: string,
    errorMessage: string,
  ) {
    await this.prisma.avatar.update({
      where: { userId },
      data: { processingStatus: 'FAILED' },
    });
    return this.prisma.avatarJob.update({
      where: { id: jobId },
      data: {
        jobStatus: 'FAILED',
        errorCode,
        errorMessage,
      },
    });
  }

  /**
   * Streams a cryptographically signed DB-backed avatar GLB/preview asset
   * (`GET /api/v1/avatars/asset/:mediaId?exp=...&sig=...`) without S3.
   */
  async fetchSignedAvatarAsset(mediaId: string, exp: string, sig: string) {
    if (!this.storageService.verifyMediaAssetSignature(mediaId, exp, sig)) {
      throw new ForbiddenException('Invalid or expired avatar asset signature');
    }
    const row = await this.prisma.media.findUnique({ where: { id: mediaId } });
    if (!row || (row.kind !== 'avatar_glb' && row.kind !== 'avatar_preview')) {
      throw new NotFoundException('Avatar asset not found');
    }
    return row;
  }

  async getUserJobs(userId: string) {
    return this.prisma.avatarJob.findMany({
      where: { userId },
      orderBy: { createdAt: 'desc' },
    });
  }

  async getSignedModelUrl(avatarId: string, userId: string) {
    const avatar = await this.prisma.avatar.findUnique({
      where: { id: avatarId },
    });

    if (!avatar) {
      throw new NotFoundException('Avatar model not found');
    }

    if (avatar.userId !== userId) {
      // Model files are private: access to someone else's GLB goes through
      // UsersService.getPeerAvatar (friend-only, preview only).
      throw new ForbiddenException('Not authorized to download this avatar model');
    }

    if (!avatar.modelStorageKey) {
      throw new NotFoundException('Avatar model not found');
    }

    const url = await this.storageService.getSignedUrl(avatar.modelStorageKey);
    return { url };
  }

  async getSignedPreviewUrl(avatarId: string, userId: string) {
    const avatar = await this.prisma.avatar.findUnique({
      where: { id: avatarId },
    });

    if (!avatar) {
      throw new NotFoundException('Avatar preview not found');
    }

    if (avatar.userId !== userId) {
      throw new ForbiddenException('Not authorized to view this avatar preview');
    }

    if (!avatar.previewStorageKey) {
      throw new NotFoundException('Avatar preview not found');
    }

    const url = await this.storageService.getSignedUrl(avatar.previewStorageKey);
    return { url };
  }

  async updateQualityLevel(userId: string, qualityLevel: 'LOW' | 'MEDIUM' | 'HIGH') {
    return this.prisma.avatar.update({
      where: { userId },
      data: { qualityLevel },
    });
  }

  /**
   * Clothing / appearance / pose / background selection for the user's
   * avatar. Values are validated in UpdateAvatarCustomizationDto and merged
   * into Avatar.customization (JSONB). Unity reads this via the peer avatar
   * endpoint during calls.
   */
  async updateCustomization(userId: string, dto: UpdateAvatarCustomizationDto) {
    const avatar = await this.prisma.avatar.findUnique({
      where: { userId },
    });

    if (!avatar) {
      throw new NotFoundException('Avatar not found — create an avatar first');
    }

    const current = ((avatar.customization as unknown as Record<string, unknown>) || {}) as Record<
      string,
      unknown
    >;

    const merged: Record<string, unknown> = {
      ...current,
      ...(dto.outfit !== undefined && { outfit: dto.outfit }),
      ...(dto.appearance !== undefined && { appearance: dto.appearance }),
      ...(dto.pose !== undefined && { pose: dto.pose }),
      ...(dto.background !== undefined && { background: dto.background }),
    };

    // Class instances lack index signatures, so serialize to a plain JSON
    // object that satisfies Prisma's InputJsonValue contract.
    const mergedJson = JSON.parse(JSON.stringify(merged)) as Prisma.InputJsonValue;

    const updated = await this.prisma.avatar.update({
      where: { userId },
      data: { customization: mergedJson },
    });

    return { customization: updated.customization };
  }

  /**
   * AI feature: the user describes their look in words (any language) and
   * Gemini turns it into a whitelist-locked customization profile which is
   * applied through the same merge path as PATCH customization.
   */
  async applyCustomizationFromDescription(userId: string, description: string) {
    if (!this.geminiService.isConfigured) {
      throw new ServiceUnavailableException(
        'AI features are not configured on this server (GEMINI_API_KEY missing)',
      );
    }

    const profile = await this.geminiService.customizationFromDescription(description);
    if (!profile) {
      throw new BadGatewayException(
        'AI analysis failed — try again in a moment, or set the customization manually',
      );
    }

    // profile has exactly the four updateCustomization sections (each partial).
    return this.updateCustomization(userId, profile as UpdateAvatarCustomizationDto);
  }

  async deleteAvatar(userId: string) {
    const avatar = await this.prisma.avatar.findUnique({
      where: { userId },
      include: { assets: true },
    });

    if (!avatar) {
      throw new NotFoundException('Avatar not found');
    }

    // Delete assets from storage or DB media cache
    const mediaIdsToDelete = new Set<string>();
    const collectKey = (key?: string | null) => {
      if (key?.startsWith('media:')) {
        mediaIdsToDelete.add(key.slice('media:'.length));
      }
    };

    for (const asset of avatar.assets) {
      collectKey(asset.storageKey);
      await this.storageService.deleteFile(asset.storageKey);
    }

    if (avatar.modelStorageKey) {
      collectKey(avatar.modelStorageKey);
      await this.storageService.deleteFile(avatar.modelStorageKey);
    }

    if (avatar.previewStorageKey) {
      collectKey(avatar.previewStorageKey);
      await this.storageService.deleteFile(avatar.previewStorageKey);
    }

    if (mediaIdsToDelete.size > 0) {
      await this.prisma.media.deleteMany({
        where: { id: { in: Array.from(mediaIdsToDelete) }, ownerId: userId },
      });
    }

    // Delete from database (assets cascade, customization dies with the row)
    await this.prisma.avatar.delete({
      where: { userId },
    });

    this.logger.log(`Avatar deleted for user ${userId}`);
    return { deleted: true };
  }
}
