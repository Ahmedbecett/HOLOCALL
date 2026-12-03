import {
  Injectable,
  NotFoundException,
  BadRequestException,
  ConflictException,
} from '@nestjs/common';
import { PrismaService } from '../common/prisma/prisma.service';
import { NotificationsService } from '../notifications/notifications.service';
import { SendFriendRequestDto } from './dto/send-friend-request.dto';

@Injectable()
export class ContactsService {
  constructor(
    private readonly prisma: PrismaService,
    private readonly notifications: NotificationsService,
  ) {}

  async getContacts(userId: string, page: number = 1, limit: number = 50) {
    const skip = (page - 1) * limit;

    // Get accepted friendships where user is either requester or receiver
    const friendships = await this.prisma.friendship.findMany({
      where: {
        status: 'ACCEPTED',
        OR: [{ requesterId: userId }, { receiverId: userId }],
      },
      include: {
        requester: {
          select: {
            id: true,
            username: true,
            displayName: true,
            profile: { select: { profileImageKey: true, privacySettings: true } },
            avatar: { select: { previewStorageKey: true, processingStatus: true } },
            lastSeenAt: true,
          },
        },
        receiver: {
          select: {
            id: true,
            username: true,
            displayName: true,
            profile: { select: { profileImageKey: true, privacySettings: true } },
            avatar: { select: { previewStorageKey: true, processingStatus: true } },
            lastSeenAt: true,
          },
        },
      },
      skip,
      take: limit,
      orderBy: { updatedAt: 'desc' },
    });

    // Map to contact format
    const contacts = friendships.map((f) => {
      const contact = f.requesterId === userId ? f.receiver : f.requester;
      const privacy = contact.profile?.privacySettings;
      const settings =
        privacy && typeof privacy === 'object' && !Array.isArray(privacy)
          ? (privacy as Record<string, unknown>)
          : {};
      const showOnline = settings.showOnline !== false;
      const isOnline = Boolean(
        showOnline && contact.lastSeenAt && Date.now() - contact.lastSeenAt.getTime() < 120_000,
      );
      const { lastSeenAt, profile, ...safeContact } = contact;
      void lastSeenAt;
      return {
        friendshipId: f.id,
        ...safeContact,
        profile: profile ? { profileImageKey: profile.profileImageKey } : null,
        isOnline,
        friendshipCreatedAt: f.createdAt,
      };
    });

    const total = await this.prisma.friendship.count({
      where: {
        status: 'ACCEPTED',
        OR: [{ requesterId: userId }, { receiverId: userId }],
      },
    });

    return {
      items: contacts,
      meta: {
        total,
        page,
        limit,
        totalPages: Math.ceil(total / limit),
        hasNextPage: skip + limit < total,
        hasPreviousPage: page > 1,
      },
    };
  }

  async getPendingRequests(userId: string) {
    const requests = await this.prisma.friendship.findMany({
      where: {
        receiverId: userId,
        status: 'PENDING',
      },
      include: {
        requester: {
          select: {
            id: true,
            username: true,
            displayName: true,
            profile: { select: { profileImageKey: true } },
          },
        },
      },
      orderBy: { createdAt: 'desc' },
    });

    return requests;
  }

  async sendRequest(userId: string, dto: SendFriendRequestDto) {
    const receiverId = dto.userId;

    // Can't send request to yourself
    if (receiverId === userId) {
      throw new BadRequestException('Cannot send friend request to yourself');
    }

    // Check receiver exists
    const receiver = await this.prisma.user.findUnique({
      where: { id: receiverId },
    });
    if (!receiver || receiver.accountStatus !== 'ACTIVE') {
      throw new NotFoundException('User not found');
    }

    // Check if blocked (either direction blocks the request)
    const block = await this.prisma.block.findFirst({
      where: {
        OR: [
          { blockerId: receiverId, blockedUserId: userId },
          { blockerId: userId, blockedUserId: receiverId },
        ],
      },
    });

    if (block) {
      throw new BadRequestException('Cannot send request to this user');
    }

    // Serialize the check-then-write so two concurrent sends cannot both
    // create rows for the same pair (server-side truth, not UI state).
    const friendship = await this.prisma
      .$transaction(
        async (tx) => {
          const existing = await tx.friendship.findFirst({
            where: {
              OR: [
                { requesterId: userId, receiverId },
                { requesterId: receiverId, receiverId: userId },
              ],
            },
          });

          if (existing) {
            if (existing.status === 'ACCEPTED') {
              throw new ConflictException('Already friends');
            }
            if (existing.status === 'PENDING') {
              // Same-direction pending: duplicate. Opposite-direction pending:
              // the other user already requested me — surface it either way.
              throw new ConflictException('Friend request already pending');
            }
            if (existing.status === 'BLOCKED') {
              throw new BadRequestException('Cannot send request to this user');
            }
            // REJECTED: the receiver declined earlier. Re-sending is allowed —
            // reset the SAME-direction row back to PENDING (no duplicate row,
            // no unique-constraint 500).
            if (
              existing.status === 'REJECTED' &&
              existing.requesterId === userId &&
              existing.receiverId === receiverId
            ) {
              return tx.friendship.update({
                where: { id: existing.id },
                data: { status: 'PENDING' },
              });
            }
            // REJECTED in the opposite direction: the unique constraint is
            // directional, so a fresh request from me is a new, valid row.
          }

          return tx.friendship.create({
            data: {
              requesterId: userId,
              receiverId,
              status: 'PENDING',
            },
          });
        },
        { isolationLevel: 'Serializable' },
      )
      .catch((err) => {
        // Last-resort guard for the directional unique constraint under a
        // race (two concurrent sends of the same pair+direction). Any other
        // error is a real failure — rethrow it untouched.
        if (err instanceof ConflictException || err instanceof BadRequestException) throw err;
        if (
          typeof err === 'object' &&
          err !== null &&
          (err as { code?: string }).code === 'P2002'
        ) {
          throw new ConflictException('Friend request already exists');
        }
        throw err;
      });

    const requester = await this.prisma.user.findUnique({
      where: { id: userId },
      select: { displayName: true, username: true },
    });

    if (requester) {
      await this.notifications.createFriendRequestNotification(
        receiverId,
        requester.displayName || requester.username,
      );
    }

    return friendship;
  }

  async acceptRequest(userId: string, requestId: string) {
    // ATOMIC accept: the where-clause includes status=PENDING and
    // receiverId=me, so double-taps, replays and the requester trying to
    // accept their own request all update zero rows (server-side authz).
    const res = await this.prisma.friendship.updateMany({
      where: {
        id: requestId,
        receiverId: userId,
        status: 'PENDING',
      },
      data: { status: 'ACCEPTED' },
    });

    if (res.count === 0) {
      const row = await this.prisma.friendship.findUnique({ where: { id: requestId } });
      if (!row) throw new NotFoundException('Friend request not found');
      if (row.receiverId !== userId) {
        throw new NotFoundException('Friend request not found');
      }
      // Already processed (ACCEPTED / REJECTED) — do not re-process.
      throw new ConflictException('Friend request already processed');
    }

    const row = await this.prisma.friendship.findUnique({ where: { id: requestId } });

    const accepter = await this.prisma.user.findUnique({
      where: { id: userId },
      select: { displayName: true, username: true },
    });

    // Let the requester know they are now a contact (enables calls).
    if (row && accepter) {
      await this.notifications.createFriendRequestNotification(
        row.requesterId,
        `${accepter.displayName || accepter.username} accepted`,
      );
    }

    return row;
  }

  async rejectRequest(userId: string, requestId: string) {
    // ATOMIC reject (same guarantees as acceptRequest).
    const res = await this.prisma.friendship.updateMany({
      where: {
        id: requestId,
        receiverId: userId,
        status: 'PENDING',
      },
      data: { status: 'REJECTED' },
    });

    if (res.count === 0) {
      const row = await this.prisma.friendship.findUnique({ where: { id: requestId } });
      if (!row || row.receiverId !== userId) {
        throw new NotFoundException('Friend request not found');
      }
      throw new ConflictException('Friend request already processed');
    }

    // No friendship is created; the row keeps status REJECTED so the same
    // receiver cannot be asked to process it twice, while the requester
    // may send a fresh request later (sendRequest resets it to PENDING).
    return { ok: true, id: requestId, status: 'REJECTED' };
  }

  /** Requests I SENT that are still awaiting the other user's answer. */
  async getSentRequests(userId: string) {
    const requests = await this.prisma.friendship.findMany({
      where: {
        requesterId: userId,
        status: 'PENDING',
      },
      include: {
        receiver: {
          select: {
            id: true,
            username: true,
            displayName: true,
            profile: { select: { profileImageKey: true } },
          },
        },
      },
      orderBy: { createdAt: 'desc' },
    });

    return requests;
  }

  async removeContact(userId: string, contactId: string) {
    const friendship = await this.prisma.friendship.findFirst({
      where: {
        status: 'ACCEPTED',
        OR: [
          { requesterId: userId, receiverId: contactId },
          { requesterId: contactId, receiverId: userId },
        ],
      },
    });

    if (!friendship) {
      throw new NotFoundException('Friendship not found');
    }

    await this.prisma.friendship.delete({
      where: { id: friendship.id },
    });
  }

  async blockUser(userId: string, targetUserId: string) {
    if (targetUserId === userId) {
      throw new BadRequestException('Cannot block yourself');
    }

    // Remove any existing friendship
    await this.prisma.friendship.deleteMany({
      where: {
        OR: [
          { requesterId: userId, receiverId: targetUserId },
          { requesterId: targetUserId, receiverId: userId },
        ],
      },
    });

    // Create block
    const block = await this.prisma.block.create({
      data: {
        blockerId: userId,
        blockedUserId: targetUserId,
      },
    });

    return block;
  }
  /** Remove an existing block (G: block management UI). */
  async unblockUser(userId: string, targetUserId: string) {
    const res = await this.prisma.block.deleteMany({
      where: { blockerId: userId, blockedUserId: targetUserId },
    });
    if (res.count === 0) throw new NotFoundException('Not blocked');
    return { ok: true, unblocked: targetUserId };
  }

  /** All users I have blocked (G: blocked list UI). */
  async listBlocked(userId: string) {
    const blocks = await this.prisma.block.findMany({
      where: { blockerId: userId },
      orderBy: { createdAt: 'desc' },
      include: {
        blocked: {
          select: {
            id: true,
            username: true,
            displayName: true,
            profile: { select: { profileImageKey: true } },
          },
        },
      },
    });
    return blocks.map((b) => ({ id: b.id, user: b.blocked, createdAt: b.createdAt }));
  }
}
