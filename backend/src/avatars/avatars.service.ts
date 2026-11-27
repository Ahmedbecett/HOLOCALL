import { Injectable, NotFoundException, BadRequestException, Logger } from '@nestjs/common';
import { InjectQueue } from '@nestjs/bull';
import { Queue } from 'bull';
import { ConfigService } from '@nestjs/config';
import { PrismaService } from '../common/prisma/prisma.service';
import { StorageService } from '../storage/storage.service';
import { CreateAvatarJobDto } from './dto/create-avatar-job.dto';

@Injectable()
export class AvatarsService {
  private readonly logger = new Logger(AvatarsService.name);

  constructor(
    private readonly prisma: PrismaService,
    private readonly storageService: StorageService,
    private readonly configService: ConfigService,
    @InjectQueue('avatar-reconstruction') private readonly avatarQueue: Queue,
  ) {}

  async getMyAvatar(userId: string) {
    const avatar = await this.prisma.avatar.findUnique({
      where: { userId },
      include: { assets: true },
    });

    return avatar;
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
    const provider = this.configService.get<string>('AVATAR_RECON_PROVIDER', 'placeholder');

    // Validate input files
    if (!dto.inputFileKeys || dto.inputFileKeys.length === 0) {
      throw new BadRequestException('At least one input file is required');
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
    await this.avatarQueue.add('reconstruct', {
      jobId: job.id,
      userId,
      inputFileKeys: dto.inputFileKeys,
      provider,
      qualityLevel: dto.qualityLevel || 'MEDIUM',
    }, {
      attempts: 3,
      backoff: { type: 'exponential', delay: 2000 },
    });

    this.logger.log(`Avatar reconstruction job created: ${job.id} for user: ${userId}`);

    return job;
  }

  async getJobStatus(jobId: string) {
    const job = await this.prisma.avatarJob.findUnique({
      where: { id: jobId },
    });

    if (!job) {
      throw new NotFoundException('Avatar job not found');
    }

    return job;
  }

  async getUserJobs(userId: string) {
    return this.prisma.avatarJob.findMany({
      where: { userId },
      orderBy: { createdAt: 'desc' },
    });
  }

  async getSignedModelUrl(avatarId: string) {
    const avatar = await this.prisma.avatar.findUnique({
      where: { id: avatarId },
    });

    if (!avatar || !avatar.modelStorageKey) {
      throw new NotFoundException('Avatar model not found');
    }

    const url = await this.storageService.getSignedUrl(avatar.modelStorageKey);
    return { url };
  }

  async getSignedPreviewUrl(avatarId: string) {
    const avatar = await this.prisma.avatar.findUnique({
      where: { id: avatarId },
    });

    if (!avatar || !avatar.previewStorageKey) {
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

    // Delete from database
    await this.prisma.avatar.delete({
      where: { userId },
    });
  }
}
