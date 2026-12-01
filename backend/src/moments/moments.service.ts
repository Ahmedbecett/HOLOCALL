import { Injectable, ForbiddenException, BadRequestException } from '@nestjs/common';
import { PrismaService } from '../common/prisma/prisma.service';

const MOMENT_SELECT = {
  id: true,
  userId: true,
  kind: true,
  text: true,
  mediaId: true,
  audience: true,
  createdAt: true,
  expiresAt: true,
  user: {
    select: {
      id: true,
      username: true,
      displayName: true,
      profile: { select: { profileImageKey: true } },
    },
  },
  _count: { select: { views: true } },
};

export interface MomentResponse {
  id: string;
  userId: string;
  mine: boolean;
  kind: string;
  text: string | null;
  mediaId: string | null;
  createdAt: Date;
  expiresAt: Date;
  user: {
    id: string;
    username: string;
    displayName: string | null;
    profile?: { profileImageKey: string | null } | null;
  };
  viewersCount: number;
  viewedByMe: boolean;
}

/**
 * HOLO MOMENTS — 24h stories shared with accepted friends only.
 * Expiry is enforced at query time (expiresAt > now); a periodic cleanup
 * is unnecessary because expired rows are simply never returned.
 */
@Injectable()
export class MomentsService {
  constructor(private readonly prisma: PrismaService) {}

  private async friendIdsOf(userId: string): Promise<string[]> {
    const friendships = await this.prisma.friendship.findMany({
      where: { status: 'ACCEPTED', OR: [{ requesterId: userId }, { receiverId: userId }] },
      select: { requesterId: true, receiverId: true },
    });
    return friendships.map((f) => (f.requesterId === userId ? f.receiverId : f.requesterId));
  }

  async create(
    userId: string,
    dto: { kind: string; text?: string; mediaId?: string },
  ): Promise<MomentResponse> {
    const kind = dto.kind === 'IMAGE' ? 'IMAGE' : 'TEXT';
    if (kind === 'TEXT' && !dto.text?.trim()) {
      throw new BadRequestException('Text moment requires text');
    }
    if (kind === 'IMAGE' && !dto.mediaId) {
      throw new BadRequestException('Image moment requires mediaId');
    }
    if (dto.mediaId) {
      const media = await this.prisma.media.findUnique({ where: { id: dto.mediaId } });
      if (!media || media.ownerId !== userId) {
        throw new BadRequestException('Media not found or not yours');
      }
    }
    const expiresAt = new Date(Date.now() + 24 * 60 * 60 * 1000);
    const created = await this.prisma.moment.create({
      data: {
        userId,
        kind,
        text: kind === 'TEXT' ? dto.text!.trim() : null,
        mediaId: kind === 'IMAGE' ? dto.mediaId! : null,
        audience: 'FRIENDS',
        expiresAt,
      },
      select: MOMENT_SELECT,
    });
    return this.toResponse(created, userId);
  }

  async list(userId: string): Promise<MomentResponse[]> {
    const friendIds = await this.friendIdsOf(userId);
    const authors = [...new Set([userId, ...friendIds])];
    const moments = await this.prisma.moment.findMany({
      where: { userId: { in: authors }, expiresAt: { gt: new Date() } },
      orderBy: { createdAt: 'desc' },
      take: 200,
      select: MOMENT_SELECT,
    });
    const viewed = await this.prisma.momentView.findMany({
      where: { viewerId: userId, momentId: { in: moments.map((m) => m.id) } },
      select: { momentId: true },
    });
    const viewedSet = new Set(viewed.map((v) => v.momentId));
    return moments.map((m) => ({ ...this.toResponse(m, userId), viewedByMe: viewedSet.has(m.id) }));
  }

  async view(userId: string, momentId: string): Promise<{ viewed: boolean }> {
    const moment = await this.prisma.moment.findUnique({ where: { id: momentId } });
    if (!moment || moment.expiresAt <= new Date()) {
      throw new BadRequestException('Moment not available');
    }
    const friendIds = await this.friendIdsOf(userId);
    if (moment.userId !== userId && !friendIds.includes(moment.userId)) {
      throw new ForbiddenException('Moment is shared with friends only');
    }
    await this.prisma.momentView.upsert({
      where: { momentId_viewerId: { momentId, viewerId: userId } },
      create: { momentId, viewerId: userId },
      update: {},
    });
    return { viewed: true };
  }

  async viewers(
    userId: string,
    momentId: string,
  ): Promise<
    Array<{
      id: string;
      username: string;
      displayName: string | null;
      profileImageKey: string | null;
      viewedAt: Date;
    }>
  > {
    const moment = await this.prisma.moment.findUnique({ where: { id: momentId } });
    if (!moment || moment.userId !== userId) {
      throw new ForbiddenException('Only the author can see viewers');
    }
    const views = await this.prisma.momentView.findMany({
      where: { momentId },
      orderBy: { viewedAt: 'desc' },
      include: {
        // viewer identity via moment-side join is not modeled; query users.
      },
    });
    const users = await this.prisma.user.findMany({
      where: { id: { in: views.map((v) => v.viewerId) } },
      select: {
        id: true,
        username: true,
        displayName: true,
        profile: { select: { profileImageKey: true } },
      },
    });
    const byId = new Map(users.map((u): [string, (typeof users)[number]] => [u.id, u]));
    return views
      .map((v) => {
        const u = byId.get(v.viewerId);
        return u
          ? {
              id: u.id,
              username: u.username,
              displayName: u.displayName,
              profileImageKey: u.profile?.profileImageKey ?? null,
              viewedAt: v.viewedAt,
            }
          : null;
      })
      .filter((x): x is NonNullable<typeof x> => x !== null);
  }

  async remove(userId: string, momentId: string): Promise<{ deleted: boolean }> {
    const moment = await this.prisma.moment.findUnique({ where: { id: momentId } });
    if (!moment || moment.userId !== userId) {
      throw new ForbiddenException('Only the author can delete a moment');
    }
    await this.prisma.moment.delete({ where: { id: momentId } });
    return { deleted: true };
  }

  private toResponse(
    m: {
      id: string;
      userId: string;
      kind: string;
      text: string | null;
      mediaId: string | null;
      createdAt: Date;
      expiresAt: Date;
      user: {
        id: string;
        username: string;
        displayName: string | null;
        profile?: { profileImageKey: string | null } | null;
      };
      _count: { views: number };
    },
    userId: string,
  ): MomentResponse {
    return {
      id: m.id,
      userId: m.userId,
      mine: m.userId === userId,
      kind: m.kind,
      text: m.text,
      mediaId: m.mediaId,
      createdAt: m.createdAt,
      expiresAt: m.expiresAt,
      user: m.user,
      viewersCount: m._count.views,
      viewedByMe: false,
    };
  }
}
