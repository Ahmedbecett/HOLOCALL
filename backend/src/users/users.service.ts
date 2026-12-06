import {
  Injectable,
  NotFoundException,
  ConflictException,
  ForbiddenException,
} from '@nestjs/common';
import { Avatar, CallStatus } from '@prisma/client';
import { PrismaService } from '../common/prisma/prisma.service';
import { StorageService } from '../storage/storage.service';
import { UpdateUserDto } from './dto/update-user.dto';

function privacyRecord(value: unknown): Record<string, unknown> {
  return value && typeof value === 'object' && !Array.isArray(value)
    ? (value as Record<string, unknown>)
    : {};
}

function visibility(value: unknown, fallback: string): string {
  return typeof value === 'string' ? value.trim().toLowerCase() : fallback;
}

function visibleToFriendsOrPublic(
  access: unknown,
  isFriend: boolean,
  fallback = 'public',
): boolean {
  const value = visibility(access, fallback);
  return value === 'public' || (value === 'friends' && isFriend);
}

@Injectable()
export class UsersService {
  constructor(
    private readonly prisma: PrismaService,
    private readonly storageService: StorageService,
  ) {}

  async findById(userId: string) {
    // Presence heartbeat: any authenticated "who am I" refresh marks the user online.
    await this.prisma.user
      .update({
        where: { id: userId },
        data: { lastSeenAt: new Date() },
      })
      .catch(() => undefined);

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

  /** Viewer-aware user card for the public profile route. Never returns e-mail,
   * birth date, account flags, password metadata, raw avatar storage keys, or the
   * full privacy document. */
  async findPublicById(viewerId: string, targetUserId: string) {
    if (viewerId === targetUserId) return this.findById(targetUserId);

    const target = await this.prisma.user.findUnique({
      where: { id: targetUserId },
      select: {
        id: true,
        username: true,
        displayName: true,
        accountStatus: true,
        lastSeenAt: true,
        profile: {
          select: {
            id: true,
            userId: true,
            bio: true,
            profileImageKey: true,
            countryCode: true,
            language: true,
            privacySettings: true,
          },
        },
        avatar: { select: { processingStatus: true } },
      },
    });
    if (!target || target.accountStatus !== 'ACTIVE') {
      throw new NotFoundException('User not found');
    }

    const [friendship, block] = await Promise.all([
      this.prisma.friendship.findFirst({
        where: {
          status: 'ACCEPTED',
          OR: [
            { requesterId: viewerId, receiverId: targetUserId },
            { requesterId: targetUserId, receiverId: viewerId },
          ],
        },
        select: { id: true },
      }),
      this.prisma.block.findFirst({
        where: {
          OR: [
            { blockerId: viewerId, blockedUserId: targetUserId },
            { blockerId: targetUserId, blockedUserId: viewerId },
          ],
        },
        select: { id: true },
      }),
    ]);
    if (block) throw new NotFoundException('User not found');

    const isFriend = Boolean(friendship);
    const privacy = privacyRecord(target.profile?.privacySettings);
    const requestedVisibility = visibility(privacy.profileVisibility, 'public');
    const profileVisibility = ['public', 'friends', 'private'].includes(requestedVisibility)
      ? requestedVisibility
      : 'private';
    const allowStrangers = privacy.allowStrangers !== false;
    if (
      profileVisibility === 'private' ||
      (profileVisibility === 'friends' && !isFriend) ||
      (!allowStrangers && !isFriend)
    ) {
      throw new ForbiddenException('This profile is not visible to you');
    }

    const profile = target.profile
      ? {
          id: target.profile.id,
          userId: target.profile.userId,
          bio: visibleToFriendsOrPublic(privacy.bioVisibility, isFriend, profileVisibility)
            ? target.profile.bio
            : null,
          profileImageKey: visibleToFriendsOrPublic(
            privacy.profileImageVisibility,
            isFriend,
            profileVisibility,
          )
            ? target.profile.profileImageKey
            : null,
          countryCode: null,
          language: null,
          privacySettings: null,
        }
      : null;
    const showOnline = privacy.showOnline !== false;
    const isOnline = Boolean(
      showOnline && target.lastSeenAt && Date.now() - target.lastSeenAt.getTime() < 120_000,
    );

    return {
      id: target.id,
      username: target.username,
      displayName: target.displayName,
      profile,
      avatar: target.avatar ? { processingStatus: target.avatar.processingStatus } : null,
      isFriend,
      isOnline,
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
   * Search users for the add-friend flow, annotated with the caller's
   * relationship to each result so the UI can show Add / Pending / Friends.
   * Blocked users (either direction) are filtered out entirely.
   */
  async searchUsersWithStatus(query: string, meId: string, limit: number = 20) {
    const q = (query || '').trim();
    if (q.length < 2) {
      return [];
    }

    const users = await this.searchUsers(q.slice(0, 30), meId, limit);
    if (users.length === 0) {
      return [];
    }

    // Blocked (either direction) → hidden from search results.
    const blocks = await this.prisma.block.findMany({
      where: {
        OR: [{ blockerId: meId }, { blockedUserId: meId }],
      },
      select: { blockerId: true, blockedUserId: true },
    });
    const blockedIds = new Set<string>();
    for (const b of blocks) {
      if (b.blockerId === meId) blockedIds.add(b.blockedUserId);
      else blockedIds.add(b.blockerId);
    }

    const ids = users.map((u) => u.id).filter((id) => !blockedIds.has(id));

    // Friendships between me and any result (need the row id so the UI can
    // accept/decline an incoming request straight from search results).
    const friendships = ids.length
      ? await this.prisma.friendship.findMany({
          where: {
            OR: [
              { requesterId: meId, receiverId: { in: ids } },
              { receiverId: meId, requesterId: { in: ids } },
            ],
          },
          select: {
            id: true,
            requesterId: true,
            receiverId: true,
            status: true,
          },
        })
      : [];

    const statusFor = (otherId: string): { status: string; requestId: string | null } => {
      const f = friendships.find(
        (x) =>
          (x.requesterId === meId && x.receiverId === otherId) ||
          (x.receiverId === meId && x.requesterId === otherId),
      );
      if (!f) return { status: 'NONE', requestId: null };
      if (f.status === 'ACCEPTED') return { status: 'FRIENDS', requestId: f.id };
      return {
        status: f.requesterId === meId ? 'PENDING_SENT' : 'PENDING_RECEIVED',
        requestId: f.id,
      };
    };

    return users
      .filter((u) => !blockedIds.has(u.id))
      .map((u) => {
        const rel = statusFor(u.id);
        return {
          id: u.id,
          username: u.username,
          displayName: u.displayName,
          profileImageKey: u.profile?.profileImageKey ?? null,
          avatarPreviewKey: u.avatar?.previewStorageKey ?? null,
          friendshipStatus: rel.status,
          /** Friendship row id when a request/friendship exists (accept/decline target). */
          friendshipRequestId: rel.requestId,
        };
      });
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
      const [friendship, block, activeCall] = await Promise.all([
        this.prisma.friendship.findFirst({
          where: {
            status: 'ACCEPTED',
            OR: [
              { requesterId: requesterId, receiverId: targetUserId },
              { requesterId: targetUserId, receiverId: requesterId },
            ],
          },
          select: { id: true },
        }),
        this.prisma.block.findFirst({
          where: {
            OR: [
              { blockerId: requesterId, blockedUserId: targetUserId },
              { blockerId: targetUserId, blockedUserId: requesterId },
            ],
          },
          select: { id: true },
        }),
        this.prisma.call.findFirst({
          where: {
            status: { in: [CallStatus.INITIATED, CallStatus.RINGING, CallStatus.CONNECTED] },
            OR: [
              { callerId: requesterId, receiverId: targetUserId },
              { callerId: targetUserId, receiverId: requesterId },
            ],
          },
          select: { id: true },
        }),
      ]);

      // A peer may render the avatar during their actual call even when they
      // were permitted to call through an existing DM rather than friendship.
      // Blocking always wins; avatar access outside an active call remains
      // friend-only.
      if (block || (!friendship && !activeCall)) {
        throw new ForbiddenException(
          'Avatars are visible to accepted contacts or active call peers only',
        );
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
