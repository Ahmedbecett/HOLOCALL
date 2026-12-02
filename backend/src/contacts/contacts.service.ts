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
            profile: { select: { profileImageKey: true } },
            avatar: { select: { previewStorageKey: true, processingStatus: true } },
            lastSeenAt: true,
          },
        },
        receiver: {
          select: {
            id: true,
            username: true,
            displayName: true,
            profile: { select: { profileImageKey: true } },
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
      const isOnline = contact.lastSeenAt
        ? Date.now() - new Date(contact.lastSeenAt).getTime() < 120_000
        : false;
      return {
        friendshipId: f.id,
        ...contact,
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

    // Check if already friends or request pending
    const existingFriendship = await this.prisma.friendship.findFirst({
      where: {
        OR: [
          { requesterId: userId, receiverId },
          { requesterId: receiverId, receiverId: userId },
        ],
      },
    });

    if (existingFriendship) {
      if (existingFriendship.status === 'ACCEPTED') {
        throw new ConflictException('Already friends');
      }
      if (existingFriendship.status === 'PENDING') {
        throw new ConflictException('Friend request already pending');
      }
      if (existingFriendship.status === 'BLOCKED') {
        throw new BadRequestException('Cannot send request to this user');
      }
    }

    // Check if blocked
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

    const friendship = await this.prisma.friendship.create({
      data: {
        requesterId: userId,
        receiverId,
        status: 'PENDING',
      },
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
    const friendship = await this.prisma.friendship.findFirst({
      where: {
        id: requestId,
        receiverId: userId,
        status: 'PENDING',
      },
    });

    if (!friendship) {
      throw new NotFoundException('Friend request not found');
    }

    const accepter = await this.prisma.user.findUnique({
      where: { id: userId },
      select: { displayName: true, username: true },
    });

    // Let the requester know they are now a contact (enables calls).
    if (accepter) {
      await this.notifications.createFriendRequestNotification(
        friendship.requesterId,
        `${accepter.displayName || accepter.username} accepted`,
      );
    }

    return this.prisma.friendship.update({
      where: { id: requestId },
      data: { status: 'ACCEPTED' },
    });
  }

  async rejectRequest(userId: string, requestId: string) {
    const friendship = await this.prisma.friendship.findFirst({
      where: {
        id: requestId,
        receiverId: userId,
        status: 'PENDING',
      },
    });

    if (!friendship) {
      throw new NotFoundException('Friend request not found');
    }

    return this.prisma.friendship.update({
      where: { id: requestId },
      data: { status: 'REJECTED' },
    });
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
