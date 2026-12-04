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
import { CreateAvatarJobDto } from './dto/create-avatar-job.dto';
import { UpdateAvatarCustomizationDto } from './dto/update-avatar-customization.dto';

@Injectable()
export class AvatarsService {
  private readonly logger = new Logger(AvatarsService.name);

  constructor(
    private readonly prisma: PrismaService,
    private readonly storageService: StorageService,
    private readonly configService: ConfigService,
    private readonly geminiService: GeminiService,
    @InjectQueue('avatar-reconstruction') private readonly avatarQueue: Queue,
  ) {}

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

    // Validate input files
    if (!dto.inputFileKeys || dto.inputFileKeys.length === 0) {
      throw new BadRequestException('At least one input file is required');
    }

    // Photo/consent policy: the user must confirm they own the photos AND
    // that the person depicted approved creating this avatar. This blocks
    // impersonation at the API level (reports of IMPERSONATION exist for
    // post-hoc moderation).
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

    // Input photos must live inside the user's own namespaced upload path.
    const userPrefix = `uploads/${userId}/`;
    const foreignKeys = dto.inputFileKeys.filter((k) => !k.startsWith(userPrefix));
    if (foreignKeys.length > 0) {
      throw new ForbiddenException('Input files must be uploaded by the same user');
    }

    // Create avatar job
    const job = await this.prisma.avatarJob.create({
      data: {
        userId,
        provider,
        jobStatus: 'PENDING',
        inputFiles: dto.inputFileKeys,
      },
    });

    // Create or update avatar record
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

    // Queue the reconstruction job
    await this.avatarQueue.add(
      'reconstruct',
      {
        jobId: job.id,
        userId,
        inputFileKeys: dto.inputFileKeys,
        provider,
        qualityLevel: dto.qualityLevel || 'MEDIUM',
      },
      {
        attempts: 3,
        backoff: { type: 'exponential', delay: 2000 },
      },
    );

    this.logger.log(`Avatar reconstruction job created: ${job.id} for user: ${userId}`);

    return job;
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

    return job;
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

    // Delete assets from storage
    for (const asset of avatar.assets) {
      await this.storageService.deleteFile(asset.storageKey);
    }

    if (avatar.modelStorageKey) {
      await this.storageService.deleteFile(avatar.modelStorageKey);
    }

    if (avatar.previewStorageKey) {
      await this.storageService.deleteFile(avatar.previewStorageKey);
    }

    // Delete from database (assets cascade, customization dies with the row)
    await this.prisma.avatar.delete({
      where: { userId },
    });

    this.logger.log(`Avatar deleted for user ${userId}`);
    return { deleted: true };
  }
}
