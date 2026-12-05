import { Process, Processor } from '@nestjs/bull';
import { Logger } from '@nestjs/common';
import { Job } from 'bull';
import { PrismaService } from '../../common/prisma/prisma.service';
import { StorageService } from '../../storage/storage.service';
import { AvatarReconstructionProvider } from '../providers/avatar-reconstruction.provider';
import { AvatarRiggingService } from '../rigging/avatar-rigging.service';
import { NotificationsService } from '../../notifications/notifications.service';

interface AvatarReconstructionData {
  jobId: string;
  userId: string;
  inputFileKeys: string[];
  provider: string;
  qualityLevel: string;
}

@Processor('avatar-reconstruction')
export class AvatarReconstructionProcessor {
  private readonly logger = new Logger(AvatarReconstructionProcessor.name);

  constructor(
    private readonly prisma: PrismaService,
    private readonly storageService: StorageService,
    private readonly reconstructionProvider: AvatarReconstructionProvider,
    private readonly riggingService: AvatarRiggingService,
    private readonly notifications: NotificationsService,
  ) {}

  @Process('reconstruct')
  async handleReconstruction(job: Job<AvatarReconstructionData>) {
    const { jobId, userId, inputFileKeys, qualityLevel } = job.data;
    const normalizedQualityLevel =
      qualityLevel === 'LOW' ? 'LOW' : qualityLevel === 'HIGH' ? 'HIGH' : 'MEDIUM';

    this.logger.log(`Processing avatar reconstruction: ${jobId}`);

    try {
      // Update job status
      await this.prisma.avatarJob.update({
        where: { id: jobId },
        data: {
          jobStatus: 'PROCESSING',
          startedAt: new Date(),
        },
      });

      await this.prisma.avatar.update({
        where: { userId },
        data: { processingStatus: 'PROCESSING' },
      });

      // Upload input files to provider
      await this.prisma.avatarJob.update({
        where: { id: jobId },
        data: { jobStatus: 'UPLOADING' },
      });

      await this.prisma.avatar.update({
        where: { userId },
        data: { processingStatus: 'UPLOADING' },
      });

      const { providerJobId, appearance, appearanceSource, photoNotice } =
        await this.reconstructionProvider.uploadFiles(inputFileKeys, this.storageService);

      if (photoNotice) {
        this.logger.warn(
          `Avatar appearance notice for job ${jobId}: ${photoNotice} — continuing with a clearly limited parametric avatar`,
        );
      }

      // Process / Reconstruct
      await this.prisma.avatarJob.update({
        where: { id: jobId },
        data: {
          providerJobId,
          jobStatus: 'PROCESSING',
        },
      });

      const rawResult = await this.reconstructionProvider.processAvatar(providerJobId, appearance);

      // Rigging (independent layer — Tripo animate_rig / isolated Blender worker / honest GLB inspect)
      await this.prisma.avatarJob.update({
        where: { id: jobId },
        data: { jobStatus: 'RIGGING' },
      });

      await this.prisma.avatar.update({
        where: { userId },
        data: { processingStatus: 'RIGGING' },
      });

      const result = await this.riggingService.rigAvatar(rawResult, providerJobId);

      // Optimize
      await this.prisma.avatarJob.update({
        where: { id: jobId },
        data: { jobStatus: 'OPTIMIZING' },
      });

      await this.prisma.avatar.update({
        where: { userId },
        data: { processingStatus: 'OPTIMIZING' },
      });

      // Download result
      const modelKey = `avatars/${userId}/model_${Date.now()}.glb`;
      const previewKey = `avatars/${userId}/preview_${Date.now()}.png`;

      await this.reconstructionProvider.downloadResult(
        result,
        modelKey,
        previewKey,
        this.storageService,
      );

      // Update avatar
      await this.prisma.avatar.update({
        where: { userId },
        data: {
          modelStorageKey: modelKey,
          previewStorageKey: previewKey,
          modelVersion: `v${Date.now()}`,
          qualityLevel: normalizedQualityLevel,
          processingStatus: 'COMPLETED',
        },
      });

      // Persist the exact appearance profile used to build this geometry.
      // `photo-analysis` means Gemini selected safe colors/presets; the local
      // preset is explicitly not represented as biometric reconstruction.
      // Existing user customization is retained when new fields are merged.
      if (appearance) {
        try {
          const existing = await this.prisma.avatar.findUnique({
            where: { userId },
            select: { customization: true },
          });
          const current = ((existing?.customization as unknown as Record<string, unknown>) ||
            {}) as Record<string, unknown>;
          const merged = JSON.parse(JSON.stringify({ ...current, ...appearance }));
          await this.prisma.avatar.update({
            where: { userId },
            data: { customization: merged },
          });
          this.logger.log(
            `${appearanceSource} appearance profile applied to avatar of user ${userId}`,
          );
        } catch (mergeErr) {
          this.logger.warn(
            `Failed to apply AI appearance for job ${jobId}: ${mergeErr instanceof Error ? mergeErr.message : mergeErr}`,
          );
        }
      }

      // Resolve the avatar once; findUniqueOrThrow prevents creating orphaned assets.
      const avatar = await this.prisma.avatar.findUniqueOrThrow({
        where: { userId },
        select: { id: true },
      });

      // Create asset records
      await this.prisma.avatarAsset.create({
        data: {
          avatarId: avatar.id,
          assetType: 'MODEL_GLB',
          storageKey: modelKey,
          fileSize: result.modelSize || 0,
        },
      });

      await this.prisma.avatarAsset.create({
        data: {
          avatarId: avatar.id,
          assetType: 'PREVIEW_IMAGE',
          storageKey: previewKey,
          fileSize: result.previewSize || 0,
        },
      });

      // Complete job
      await this.prisma.avatarJob.update({
        where: { id: jobId },
        data: {
          jobStatus: 'COMPLETED',
          outputKey: modelKey,
          completedAt: new Date(),
        },
      });

      await this.notifications.createAvatarCompleteNotification(userId);

      this.logger.log(`Avatar reconstruction completed: ${jobId}`);
    } catch (error) {
      this.logger.error(`Avatar reconstruction failed: ${jobId}`, error);

      await this.prisma.avatarJob.update({
        where: { id: jobId },
        data: {
          jobStatus: 'FAILED',
          errorCode: error.code || 'UNKNOWN_ERROR',
          errorMessage: error.message,
        },
      });

      await this.prisma.avatar.update({
        where: { userId },
        data: { processingStatus: 'FAILED' },
      });

      await this.notifications.createAvatarFailedNotification(userId);

      throw error;
    }
  }
}
