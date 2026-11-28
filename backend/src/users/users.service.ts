import {
  Injectable,
  NotFoundException,
  ConflictException,
  ForbiddenException,
} from '@nestjs/common';
import { Avatar } from '@prisma/client';
import { PrismaService } from '../common/prisma/prisma.service';
import { StorageService } from '../storage/storage.service';
import { UpdateUserDto } from './dto/update-user.dto';

@Injectable()
export class UsersService {
  constructor(
    private readonly prisma: PrismaService,
    private readonly storageService: StorageService,
  ) {}

  async findById(userId: string) {
    const user = await this.prisma.user.findUnique({
      where: { id: userId },
      include: {
        profile: true,
        avatar: true,
      },
    });

    if (!user) {
      throw new NotFoundException('User not found');
    }

    // Never expose password hash or internal avatar fields (consent, keys).
    const { passwordHash, avatar, ...safe } = user;
    void passwordHash;
    return {
      ...safe,
      avatar: avatar ? this.stripPrivateAvatarFields(avatar) : null,
    };
  }

  async findByUsername(username: string) {
    const user = await this.prisma.user.findUnique({
      where: { username },
      include: {
        profile: true,
        avatar: true,
      },
    });

    if (!user) {
      throw new NotFoundException('User not found');
    }

    const { passwordHash, avatar, ...safe } = user;
    void passwordHash;
    return {
      ...safe,
      avatar: avatar ? this.stripPrivateAvatarFields(avatar) : null,
    };
  }

  async update(userId: string, updateUserDto: UpdateUserDto) {
    // Check username uniqueness if changing
    if (updateUserDto.username) {
      const existing = await this.prisma.user.findUnique({
        where: { username: updateUserDto.username },
      });
      if (existing && existing.id !== userId) {
        throw new ConflictException('Username already taken');
      }
    }

    const user = await this.prisma.user.update({
      where: { id: userId },
      data: {
        ...(updateUserDto.displayName !== undefined && { displayName: updateUserDto.displayName }),
        ...(updateUserDto.username !== undefined && { username: updateUserDto.username }),
      },
      include: {
        profile: true,
      },
    });

    const { passwordHash, ...result } = user;
    return result;
  }

  async deleteAccount(userId: string) {
    await this.prisma.user.update({
      where: { id: userId },
      data: {
        accountStatus: 'DELETED',
        deletedAt: new Date(),
      },
    });
  }

  async searchUsers(query: string, excludeUserId: string, limit: number = 20) {
    const users = await this.prisma.user.findMany({
      where: {
        AND: [
          { id: { not: excludeUserId } },
          { accountStatus: 'ACTIVE' },
          {
            OR: [
              { username: { contains: query, mode: 'insensitive' } },
              { displayName: { contains: query, mode: 'insensitive' } },
            ],
          },
        ],
      },
      select: {
        id: true,
        username: true,
        displayName: true,
        profile: {
          select: {
            profileImageKey: true,
          },
        },
        avatar: {
          select: {
            previewStorageKey: true,
            processingStatus: true,
          },
        },
      },
      take: limit,
    });

    return users;
  }

  /**
   * Peer avatar for call screens (voice calls rendering the 3D character).
   * Friend-only: returns the peer's display name, AI-provenance flag,
   * processing status, customization (clothing/pose/background) and a
   * short-lived signed preview URL. Raw model access stays owner-only.
   */
  async getPeerAvatar(requesterId: string, targetUserId: string) {
    const isSelf = requesterId === targetUserId;

    const target = await this.prisma.user.findUnique({
      where: { id: targetUserId },
      select: { id: true, username: true, displayName: true, accountStatus: true },
    });

    if (!target) {
      throw new NotFoundException('User not found');
    }

    if (!isSelf) {
      const friendship = await this.prisma.friendship.findFirst({
        where: {
          status: 'ACCEPTED',
          OR: [
            { requesterId: requesterId, receiverId: targetUserId },
            { requesterId: targetUserId, receiverId: requesterId },
          ],
        },
      });

      if (!friendship) {
        throw new ForbiddenException('Avatars are visible to accepted contacts only');
      }
    }

    const avatar = await this.prisma.avatar.findUnique({
      where: { userId: targetUserId },
      select: {
        processingStatus: true,
        qualityLevel: true,
        previewStorageKey: true,
        modelStorageKey: true,
        consentVersion: true,
        customization: true,
        modelVersion: true,
      },
    });

    if (!avatar) {
      return {
        user: target,
        avatar: null,
        aiGenerated: true,
      };
    }

    // Short-lived signed URLs for the call screen: accepted contacts (or the
    // owner) may render the avatar; the URLs expire in 1 hour and never work
    // for blocked/removed contacts once they expire.
    const previewUrl = avatar.previewStorageKey
      ? await this.storageService.getSignedUrl(avatar.previewStorageKey)
      : null;
    const modelUrl = avatar.modelStorageKey
      ? await this.storageService.getSignedUrl(avatar.modelStorageKey, 3600)
      : null;

    return {
      user: target,
      avatar: {
        processingStatus: avatar.processingStatus,
        qualityLevel: avatar.qualityLevel,
        modelVersion: avatar.modelVersion,
        customization: avatar.customization,
        consentOnFile: Boolean(avatar.consentVersion),
        previewUrl,
        modelUrl,
      },
      aiGenerated: true,
    };
  }

  private stripPrivateAvatarFields(avatar: Avatar): Record<string, unknown> {
    const { modelStorageKey, previewStorageKey, consentVersion, ...publicAvatar } = avatar;
    void modelStorageKey;
    void previewStorageKey;
    void consentVersion;
    return { ...publicAvatar, aiGenerated: true };
  }
}
