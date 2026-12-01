import {
  Injectable,
  NotFoundException,
  ForbiddenException,
  BadRequestException,
  Logger,
} from '@nestjs/common';
import { PrismaService } from '../common/prisma/prisma.service';
import { SendMessageDto } from './dto/send-message.dto';
import { CreateConversationDto } from './dto/create-conversation.dto';

@Injectable()
export class MessagesService {
  private readonly logger = new Logger(MessagesService.name);

  constructor(private readonly prisma: PrismaService) {}

  async getConversations(userId: string) {
    const conversations = await this.prisma.conversation.findMany({
      where: {
        members: {
          some: { userId },
        },
      },
      include: {
        members: {
          include: {
            user: {
              select: {
                id: true,
                username: true,
                displayName: true,
                profile: { select: { profileImageKey: true } },
              },
            },
          },
        },
        messages: {
          take: 1,
          orderBy: { createdAt: 'desc' },
          select: {
            id: true,
            senderId: true,
            messageType: true,
            encryptedPayload: true,
            createdAt: true,
          },
        },
      },
      orderBy: { updatedAt: 'desc' },
    });

    // Real unread counts: incoming messages not read yet.
    const convIds = conversations.map((c) => c.id);
    const unreadGroups = convIds.length
      ? await this.prisma.message.groupBy({
          by: ['conversationId'],
          where: {
            conversationId: { in: convIds },
            senderId: { not: userId },
            readAt: null,
            deletedAt: null,
          },
          _count: { _all: true },
        })
      : [];
    const unreadByConv = new Map<string, number>(
      unreadGroups.map((g): [string, number] => [g.conversationId, g._count._all]),
    );

    return conversations.map((conv) => {
      const otherMember = conv.members.find((m) => m.userId !== userId);
      const lastMessage = conv.messages[0];
      const payload: Record<string, unknown> =
        lastMessage?.encryptedPayload &&
        typeof lastMessage.encryptedPayload === 'object' &&
        !Array.isArray(lastMessage.encryptedPayload)
          ? (lastMessage.encryptedPayload as unknown as Record<string, unknown>)
          : {};

      return {
        id: conv.id,
        conversationType: conv.conversationType,
        otherUser: otherMember?.user || null,
        lastMessage: lastMessage
          ? {
              id: lastMessage.id,
              senderId: lastMessage.senderId,
              messageType: lastMessage.messageType,
              content: typeof payload.content === 'string' ? (payload.content as string) : null,
              createdAt: lastMessage.createdAt,
            }
          : null,
        unreadCount: unreadByConv.get(conv.id) ?? 0,
        createdAt: conv.createdAt,
        updatedAt: conv.updatedAt,
      };
    });
  }

  async createConversation(userId: string, dto: CreateConversationDto) {
    // GROUP: create a multi-member conversation with accepted friends only.
    if (dto.groupMemberIds && dto.groupMemberIds.length > 0) {
      const uniqueIds = [...new Set(dto.groupMemberIds.filter((id) => id && id !== userId))];
      if (uniqueIds.length === 0) {
        throw new BadRequestException('Group needs at least one other member');
      }
      for (const friendId of uniqueIds) {
        const friendship = await this.prisma.friendship.findFirst({
          where: {
            status: 'ACCEPTED',
            OR: [
              { requesterId: userId, receiverId: friendId },
              { requesterId: friendId, receiverId: userId },
            ],
          },
        });
        if (!friendship) {
          throw new BadRequestException('Group members must be accepted friends');
        }
      }
      const group = await this.prisma.conversation.create({
        data: {
          conversationType: 'GROUP',
          members: {
            create: [userId, ...uniqueIds].map((id) => ({ userId: id })),
          },
        },
        include: {
          members: {
            include: {
              user: {
                select: {
                  id: true,
                  username: true,
                  displayName: true,
                  profile: { select: { profileImageKey: true } },
                },
              },
            },
          },
        },
      });
      return group;
    }

    // DIRECT: requires the other user id.
    if (!dto.otherUserId) {
      throw new BadRequestException('otherUserId (direct) or groupMemberIds (group) is required');
    }
    const otherUserId: string = dto.otherUserId;

    // Check if conversation already exists between these users
    const existing = await this.prisma.conversation.findFirst({
      where: {
        conversationType: 'DIRECT',
        members: {
          every: {
            userId: { in: [userId, otherUserId] },
          },
        },
        AND: {
          members: {
            some: { userId },
          },
        },
      },
    });

    if (existing) {
      return existing;
    }

    // Check block status
    const block = await this.prisma.block.findFirst({
      where: {
        OR: [
          { blockerId: otherUserId, blockedUserId: userId },
          { blockerId: userId, blockedUserId: otherUserId },
        ],
      },
    });

    if (block) {
      throw new BadRequestException('Cannot create conversation with this user');
    }

    const conversation = await this.prisma.conversation.create({
      data: {
        conversationType: 'DIRECT',
        members: {
          create: [{ userId }, { userId: otherUserId }],
        },
      },
    });

    return conversation;
  }

  async getMessages(userId: string, conversationId: string, page: number = 1, limit: number = 50) {
    // Verify membership
    const membership = await this.prisma.conversationMember.findFirst({
      where: { conversationId, userId },
    });

    if (!membership) {
      throw new ForbiddenException('Not a member of this conversation');
    }

    const skip = (page - 1) * limit;

    const messages = await this.prisma.message.findMany({
      where: {
        conversationId,
        deletedAt: null,
      },
      include: {
        sender: {
          select: {
            id: true,
            username: true,
            displayName: true,
          },
        },
      },
      skip,
      take: limit,
      orderBy: { createdAt: 'desc' },
    });

    const total = await this.prisma.message.count({
      where: { conversationId, deletedAt: null },
    });

    return {
      items: messages.reverse(), // Most recent at end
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

  /** Messenger-style reactions: per-user emoji stored inside the message payload. */
  async react(userId: string, conversationId: string, messageId: string, emoji: string) {
    const membership = await this.prisma.conversationMember.findFirst({
      where: { conversationId, userId },
    });
    if (!membership) {
      throw new ForbiddenException('Not a member of this conversation');
    }
    const message = await this.prisma.message.findFirst({
      where: { id: messageId, conversationId, deletedAt: null },
    });
    if (!message) {
      throw new NotFoundException('Message not found');
    }
    const payload = { ...(message.encryptedPayload as Record<string, unknown>) };
    const reactions = { ...((payload.reactions || {}) as Record<string, string>) };
    if (reactions[userId] === emoji) {
      delete reactions[userId];
    } else {
      reactions[userId] = emoji;
    }
    const updated = await this.prisma.message.update({
      where: { id: messageId },
      data: { encryptedPayload: { ...payload, reactions } },
    });
    return { id: updated.id, reactions };
  }

  /** Messenger-style: opening a chat marks every incoming message read. */
  async markAllRead(userId: string, conversationId: string) {
    const membership = await this.prisma.conversationMember.findFirst({
      where: { conversationId, userId },
    });
    if (!membership) {
      throw new ForbiddenException('Not a member of this conversation');
    }
    const res = await this.prisma.message.updateMany({
      where: {
        conversationId,
        senderId: { not: userId },
        readAt: null,
        deletedAt: null,
      },
      data: { readAt: new Date() },
    });
    return { marked: res.count };
  }

  async sendMessage(userId: string, conversationId: string, dto: SendMessageDto) {
    // Verify membership
    const membership = await this.prisma.conversationMember.findFirst({
      where: { conversationId, userId },
    });

    if (!membership) {
      throw new ForbiddenException('Not a member of this conversation');
    }

    // Build message payload (encrypted in production)
    const encryptedPayload = {
      content: dto.content || null,
      ...(dto.metadata || {}),
    };

    const message = await this.prisma.message.create({
      data: {
        conversationId,
        senderId: userId,
        messageType: dto.messageType,
        encryptedPayload,
        mediaStorageKey: dto.mediaStorageKey || null,
      },
      include: {
        sender: {
          select: {
            id: true,
            username: true,
            displayName: true,
          },
        },
      },
    });

    // Update conversation timestamp
    await this.prisma.conversation.update({
      where: { id: conversationId },
      data: { updatedAt: new Date() },
    });

    return message;
  }

  async markAsRead(userId: string, conversationId: string, messageId: string) {
    // Verify membership
    const membership = await this.prisma.conversationMember.findFirst({
      where: { conversationId, userId },
    });

    if (!membership) {
      throw new ForbiddenException('Not a member of this conversation');
    }

    const message = await this.prisma.message.update({
      where: { id: messageId },
      data: { readAt: new Date() },
    });

    // Update member's last read position
    await this.prisma.conversationMember.update({
      where: {
        conversationId_userId: { conversationId, userId },
      },
      data: { lastReadAt: new Date() },
    });

    return message;
  }

  async deleteMessage(userId: string, conversationId: string, messageId: string) {
    const message = await this.prisma.message.findFirst({
      where: { id: messageId, conversationId },
    });

    if (!message) {
      throw new NotFoundException('Message not found');
    }

    if (message.senderId !== userId) {
      throw new ForbiddenException('Can only delete your own messages');
    }

    await this.prisma.message.update({
      where: { id: messageId },
      data: { deletedAt: new Date() },
    });
  }
}
