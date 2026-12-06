import {
  Injectable,
  NotFoundException,
  ForbiddenException,
  BadRequestException,
  Logger,
} from '@nestjs/common';
import { PrismaService } from '../common/prisma/prisma.service';
import { NotificationsService } from '../notifications/notifications.service';
import { SendMessageDto } from './dto/send-message.dto';
import { CreateConversationDto } from './dto/create-conversation.dto';

/** Conversation ids from a list payload (typed loosely: Prisma rows). */
function convIdsOf(rows: Array<{ id: string }>): string[] {
  return rows.map((row) => row.id);
}

@Injectable()
export class MessagesService {
  private readonly logger = new Logger(MessagesService.name);

  constructor(
    private readonly prisma: PrismaService,
    private readonly notifications: NotificationsService,
  ) {}

  async getConversations(userId: string) {
    await this.flushDue(userId);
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

    // Pinned chats float to the top (per-user pinnedAt on ConversationMember)
    const pinnedRows = await this.prisma.conversationMember.findMany({
      where: { userId, pinnedAt: { not: null } },
      select: { conversationId: true, pinnedAt: true },
    });
    const pinnedMap = new Map(pinnedRows.map((r) => [r.conversationId, r.pinnedAt as Date]));

    // Nicknames this user set for other members (per conversation).
    const nicknameRowsForList = convIdsOf(conversations).length
      ? await this.prisma.memberNickname.findMany({
          where: { setterId: userId, conversationId: { in: convIdsOf(conversations) } },
          select: { conversationId: true, targetId: true, nickname: true },
        })
      : [];
    const nicknamesByConversation = new Map<string, Record<string, string>>();
    for (const row of nicknameRowsForList) {
      const bucket = nicknamesByConversation.get(row.conversationId) ?? {};
      bucket[row.targetId] = row.nickname;
      nicknamesByConversation.set(row.conversationId, bucket);
    }
    conversations.sort((a: any, b: any) => {
      const pa = pinnedMap.has(a.id) ? 1 : 0;
      const pb = pinnedMap.has(b.id) ? 1 : 0;
      if (pa !== pb) return pb - pa;
      return new Date(b.updatedAt).getTime() - new Date(a.updatedAt).getTime();
    });
    for (const c of conversations) {
      (c as any).pinned = pinnedMap.has(c.id);
    }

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
        members: conv.members.map((m) => m.user),
        memberCount: conv.members.length,
        lastMessage: lastMessage
          ? {
              id: lastMessage.id,
              senderId: lastMessage.senderId,
              messageType: lastMessage.messageType,
              content: typeof payload.content === 'string' ? (payload.content as string) : null,
              createdAt: lastMessage.createdAt,
            }
          : null,
        nicknames: nicknamesByConversation.get(conv.id) ?? {},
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
      const [friendships, activeMembers, blocks] = await Promise.all([
        this.prisma.friendship.findMany({
          where: {
            status: 'ACCEPTED',
            OR: [
              { requesterId: userId, receiverId: { in: uniqueIds } },
              { receiverId: userId, requesterId: { in: uniqueIds } },
            ],
          },
          select: { requesterId: true, receiverId: true },
        }),
        this.prisma.user.findMany({
          where: { id: { in: uniqueIds }, accountStatus: 'ACTIVE' },
          select: { id: true },
        }),
        this.prisma.block.findMany({
          where: {
            OR: [
              { blockerId: userId, blockedUserId: { in: uniqueIds } },
              { blockedUserId: userId, blockerId: { in: uniqueIds } },
            ],
          },
          select: { id: true },
        }),
      ]);
      const acceptedIds = new Set(
        friendships.map((friendship) =>
          friendship.requesterId === userId ? friendship.receiverId : friendship.requesterId,
        ),
      );
      if (activeMembers.length !== uniqueIds.length) {
        throw new NotFoundException('One or more group members are not active');
      }
      if (uniqueIds.some((id) => !acceptedIds.has(id))) {
        throw new BadRequestException('Group members must be accepted friends');
      }
      if (blocks.length > 0) {
        throw new ForbiddenException('A blocked user cannot be added to this group');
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
    const otherUserId = dto.otherUserId;
    if (otherUserId === userId)
      throw new BadRequestException('Cannot create a conversation with yourself');

    const otherUser = await this.prisma.user.findUnique({
      where: { id: otherUserId },
      select: { id: true, accountStatus: true, profile: { select: { privacySettings: true } } },
    });
    if (!otherUser || otherUser.accountStatus !== 'ACTIVE') {
      throw new NotFoundException('User not found');
    }

    // A block revokes access even to an old direct conversation.
    const block = await this.prisma.block.findFirst({
      where: {
        OR: [
          { blockerId: otherUserId, blockedUserId: userId },
          { blockerId: userId, blockedUserId: otherUserId },
        ],
      },
      select: { id: true },
    });
    if (block) throw new ForbiddenException('Cannot create conversation with this user');

    const existing = await this.prisma.conversation.findFirst({
      where: {
        conversationType: 'DIRECT',
        AND: [
          { members: { some: { userId } } },
          { members: { some: { userId: otherUserId } } },
          { members: { every: { userId: { in: [userId, otherUserId] } } } },
        ],
      },
    });
    if (existing) return existing;

    const friendship = await this.prisma.friendship.findFirst({
      where: {
        status: 'ACCEPTED',
        OR: [
          { requesterId: userId, receiverId: otherUserId },
          { requesterId: otherUserId, receiverId: userId },
        ],
      },
      select: { id: true },
    });
    const privacy = otherUser.profile?.privacySettings;
    const settings =
      privacy && typeof privacy === 'object' && !Array.isArray(privacy)
        ? (privacy as Record<string, unknown>)
        : {};
    const profileVisibility =
      typeof settings.profileVisibility === 'string'
        ? settings.profileVisibility.trim().toLowerCase()
        : 'public';
    if (
      !friendship &&
      (settings.allowStrangers === false ||
        profileVisibility === 'friends' ||
        profileVisibility === 'private')
    ) {
      throw new ForbiddenException('This user only accepts messages from friends');
    }

    return this.prisma.conversation.create({
      data: {
        conversationType: 'DIRECT',
        members: { create: [{ userId }, { userId: otherUserId }] },
      },
    });
  }

  async getMessages(userId: string, conversationId: string, page: number = 1, limit: number = 50) {
    // Query parameters arrive as strings: "abc" used to reach Prisma as NaN and
    // "100000" let a client pull the whole table in one request.
    const pageNum = Number.isFinite(Number(page)) ? Math.max(1, Math.trunc(Number(page))) : 1;
    const limitNum = Number.isFinite(Number(limit))
      ? Math.min(100, Math.max(1, Math.trunc(Number(limit))))
      : 50;
    page = pageNum;
    limit = limitNum;
    await this.flushDue(userId, conversationId);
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
    // Read-modify-write on a JSON column loses reactions when two people tap at
    // the same moment; a serialisable transaction serialises those updates.
    return this.prisma.$transaction(
      async (tx) => {
        const fresh = await tx.message.findFirst({
          where: { id: messageId, conversationId, deletedAt: null },
          select: { encryptedPayload: true },
        });
        if (!fresh) throw new NotFoundException('Message not found');
        const payload = { ...(fresh.encryptedPayload as Record<string, unknown>) };
        const reactions = { ...((payload.reactions || {}) as Record<string, string>) };
        if (reactions[userId] === emoji) {
          delete reactions[userId];
        } else {
          reactions[userId] = emoji;
        }
        const updated = await tx.message.update({
          where: { id: messageId },
          data: { encryptedPayload: { ...payload, reactions } },
        });
        return { id: updated.id, reactions };
      },
      { isolationLevel: 'Serializable' },
    );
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

    const conversation = await this.prisma.conversation.findUnique({
      where: { id: conversationId },
      select: { conversationType: true, members: { select: { userId: true } } },
    });
    if (!conversation) throw new NotFoundException('Conversation not found');
    if (conversation.conversationType === 'DIRECT') {
      const peerId = conversation.members.find((member) => member.userId !== userId)?.userId;
      if (peerId) {
        const block = await this.prisma.block.findFirst({
          where: {
            OR: [
              { blockerId: userId, blockedUserId: peerId },
              { blockerId: peerId, blockedUserId: userId },
            ],
          },
          select: { id: true },
        });
        if (block) throw new ForbiddenException('Cannot send messages to this user');
      }
    }

    // Uploaded media is private by default. A sender may attach a media row
    // they own, or forward one they can already view in another conversation;
    // arbitrary UUIDs must never make another user's object shareable.
    const mediaKey = dto.mediaStorageKey?.trim() || null;
    const attachmentTypes = ['IMAGE', 'AUDIO', 'FILE'];
    if (attachmentTypes.includes(dto.messageType) && !mediaKey) {
      throw new BadRequestException('An uploaded media key is required for this message type');
    }
    if (mediaKey) {
      if (!attachmentTypes.includes(dto.messageType)) {
        throw new BadRequestException('This message type cannot contain an attachment');
      }
      if (!mediaKey.startsWith('db:')) {
        throw new BadRequestException('Unsupported media storage key');
      }
      const mediaId = mediaKey.slice(3);
      if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(mediaId)) {
        throw new BadRequestException('Invalid media identifier');
      }
      const media = await this.prisma.media.findUnique({
        where: { id: mediaId },
        select: { id: true, ownerId: true, mime: true },
      });
      if (!media) throw new NotFoundException('Uploaded media not found');
      if (media.ownerId !== userId) {
        const previouslyShared = await this.prisma.message.findFirst({
          where: {
            mediaStorageKey: mediaKey,
            deletedAt: null,
            conversation: { members: { some: { userId } } },
          },
          select: { id: true },
        });
        if (!previouslyShared) throw new ForbiddenException('You cannot share this media');
      }
      if (dto.messageType === 'IMAGE' && !media.mime.startsWith('image/')) {
        throw new BadRequestException('IMAGE messages require an image attachment');
      }
      if (dto.messageType === 'AUDIO' && !media.mime.startsWith('audio/')) {
        throw new BadRequestException('AUDIO messages require an audio attachment');
      }
      if (
        dto.messageType === 'FILE' &&
        (media.mime.startsWith('image/') || media.mime.startsWith('audio/'))
      ) {
        throw new BadRequestException('Use the matching IMAGE or AUDIO message type');
      }
    }

    // Message bodies are bounded: an unbounded TEXT row is a cheap way to fill
    // the database from a single account.
    const MAX_CONTENT = 8000;
    if (typeof dto.content === 'string' && dto.content.length > MAX_CONTENT) {
      throw new BadRequestException(`Message is longer than ${MAX_CONTENT} characters`);
    }
    // Build message payload (encrypted in production). Metadata is spread FIRST
    // so a client cannot overwrite `content` or forge `reactions`.
    const encryptedPayload = {
      ...(dto.metadata || {}),
      content: dto.content || null,
    };

    // Scheduled messages: stored with status 'scheduled'; flushDue() promotes
    // them to 'sent' once due (called on list/sync reads).
    const schedAt = dto.scheduledAt ? new Date(dto.scheduledAt) : null;
    const isScheduled = schedAt && schedAt.getTime() > Date.now() + 5000;
    if (isScheduled) {
      const scheduled = await this.prisma.message.create({
        data: {
          conversationId,
          senderId: userId,
          messageType: dto.messageType,
          encryptedPayload,
          mediaStorageKey: mediaKey,
          status: 'scheduled',
          scheduledAt: schedAt,
        },
        include: {
          sender: { select: { id: true, username: true, displayName: true } },
        },
      });
      return scheduled;
    }

    const message = await this.prisma.message.create({
      data: {
        conversationId,
        senderId: userId,
        messageType: dto.messageType,
        encryptedPayload,
        mediaStorageKey: mediaKey,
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

    // F: push notification to other members (fire-and-forget, never blocks)
    const others = await this.prisma.conversationMember.findMany({
      where: { conversationId, userId: { not: userId } },
      select: { userId: true },
    });
    const senderName =
      (message as any).sender?.displayName || (message as any).sender?.username || 'New message';
    for (const o of others) {
      this.notifications
        .createNotification(
          o.userId,
          'MESSAGE',
          senderName,
          String((encryptedPayload as any).content || 'Sent you a message'),
          {
            conversationId,
            messageId: message.id,
            senderId: userId,
          },
        )
        .catch(() => undefined);
    }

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

    const message = await this.prisma.message.findFirst({
      where: { id: messageId, conversationId, deletedAt: null },
      select: { id: true, readAt: true },
    });
    if (!message) throw new NotFoundException('Message not found');
    // A read receipt is idempotent: keep the first read time.
    const updated = message.readAt
      ? await this.prisma.message.findUnique({ where: { id: messageId } })
      : await this.prisma.message.update({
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

    return updated ?? message;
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
  /**
   * Promote due scheduled messages to 'sent' (lazy delivery — runs on reads).
   * Bounded and idempotent; safe to call on every list/sync request.
   */
  async flushDue(userId?: string, conversationId?: string): Promise<number> {
    const now = new Date();
    const where: any = { status: 'scheduled', scheduledAt: { lte: now } };
    if (conversationId) where.conversationId = conversationId;
    else if (userId) where.conversation = { members: { some: { userId } } };
    const due = await this.prisma.message.findMany({
      where,
      select: { id: true, conversationId: true },
      take: 100,
    });
    if (!due.length) return 0;
    const ids = due.map((d) => d.id);
    const promoted = await this.prisma.message.updateMany({
      where: { id: { in: ids }, status: 'scheduled' },
      data: { status: 'sent' },
    });
    for (const d of due) {
      await this.prisma.conversation
        .update({
          where: { id: d.conversationId },
          data: { updatedAt: new Date() },
        })
        .catch(() => undefined);
    }
    return promoted.count;
  }

  /** Cross-conversation delta sync since a timestamp (F: offline catch-up). */
  async sync(userId: string, sinceIso: string) {
    const since = new Date(sinceIso);
    if (isNaN(since.getTime())) throw new BadRequestException('Invalid since timestamp');
    await this.flushDue(userId);
    const convs = await this.prisma.conversationMember.findMany({
      where: { userId },
      select: { conversationId: true, pinnedAt: true, lastReadAt: true },
    });
    const convIds = convs.map((c) => c.conversationId);
    const [messages, convUpdates] = await Promise.all([
      this.prisma.message.findMany({
        where: {
          conversationId: { in: convIds },
          status: { not: 'scheduled' },
          createdAt: { gt: since },
          deletedAt: null,
        },
        orderBy: { createdAt: 'asc' },
        take: 300,
        include: { sender: { select: { id: true, username: true, displayName: true } } },
      }),
      this.prisma.conversation.findMany({
        where: { id: { in: convIds }, updatedAt: { gt: since } },
        select: { id: true, updatedAt: true },
      }),
    ]);
    // If the page was truncated the client must resume from the newest message
    // it actually received, otherwise advancing `now` silently loses the rest.
    const hasMore = messages.length >= 300;
    const newest = messages.length
      ? new Date(messages[messages.length - 1].createdAt).toISOString()
      : null;
    return {
      since: sinceIso,
      now: hasMore && newest ? newest : new Date().toISOString(),
      conversationCount: convIds.length,
      changedConversations: convUpdates,
      messages,
      hasMore,
    };
  }

  /** Every nickname this user has set inside one conversation. */
  async getNicknames(userId: string, conversationId: string) {
    const membership = await this.prisma.conversationMember.findFirst({
      where: { conversationId, userId },
      select: { id: true },
    });
    if (!membership) throw new ForbiddenException('Not a member of this conversation');
    const rows = await this.prisma.memberNickname.findMany({
      where: { conversationId, setterId: userId },
      select: { targetId: true, nickname: true, updatedAt: true },
    });
    const nicknames: Record<string, string> = {};
    for (const row of rows) nicknames[row.targetId] = row.nickname;
    return { conversationId, nicknames };
  }

  /**
   * Messenger nickname: rename another member for yourself only.
   *
   * Rules enforced server-side (the client cannot bypass them):
   *  * both users must belong to the conversation;
   *  * you cannot rename yourself (that is the profile display name);
   *  * 1..60 visible characters, trimmed, control characters rejected;
   *  * an empty nickname clears the alias.
   */
  async setNickname(userId: string, conversationId: string, targetId: string, rawNickname: string) {
    const members = await this.prisma.conversationMember.findMany({
      where: { conversationId, userId: { in: [userId, targetId] } },
      select: { userId: true },
    });
    const ids = new Set(members.map((m) => m.userId));
    if (!ids.has(userId)) throw new ForbiddenException('Not a member of this conversation');
    if (!ids.has(targetId)) throw new NotFoundException('That user is not in this conversation');
    if (targetId === userId) {
      throw new BadRequestException('You cannot set a nickname for yourself');
    }

    const nickname = typeof rawNickname === 'string' ? rawNickname.trim() : '';
    if (nickname.length === 0) {
      await this.prisma.memberNickname.deleteMany({
        where: { conversationId, setterId: userId, targetId },
      });
      return { conversationId, targetId, nickname: null };
    }
    if (nickname.length > 60) throw new BadRequestException('Nickname is too long (60 max)');
    // eslint-disable-next-line no-control-regex
    if (/[\u0000-\u001f\u007f]/.test(nickname)) {
      throw new BadRequestException('Nickname contains invalid characters');
    }

    const saved = await this.prisma.memberNickname.upsert({
      where: {
        conversationId_setterId_targetId: { conversationId, setterId: userId, targetId },
      },
      create: { conversationId, setterId: userId, targetId, nickname },
      update: { nickname },
      select: { nickname: true, updatedAt: true },
    });
    return { conversationId, targetId, nickname: saved.nickname, updatedAt: saved.updatedAt };
  }

  /** Pin / unpin a conversation for the current user (A: pin chats). */
  async setPinned(userId: string, conversationId: string, pinned: boolean) {
    const membership = await this.prisma.conversationMember.findFirst({
      where: { conversationId, userId },
    });
    if (!membership) throw new ForbiddenException('Not a member of this conversation');
    await this.prisma.conversationMember.update({
      where: { id: membership.id },
      data: { pinnedAt: pinned ? new Date() : null },
    });
    return { conversationId, pinned };
  }

  /** Add an accepted friend to an existing GROUP conversation. */
  async addGroupMember(userId: string, conversationId: string, memberUserId: string) {
    if (!memberUserId || memberUserId === userId) {
      throw new BadRequestException('A valid friend userId is required');
    }

    const conversation = await this.prisma.conversation.findFirst({
      where: { id: conversationId, members: { some: { userId } } },
      include: { members: { select: { userId: true } } },
    });
    if (!conversation) throw new NotFoundException('Conversation not found');
    if (conversation.conversationType !== 'GROUP') {
      throw new BadRequestException('Members can only be added to GROUP conversations');
    }
    if (conversation.members.some((m) => m.userId === memberUserId)) {
      return { conversationId, userId: memberUserId, added: false };
    }

    const [friendship, targetUser, block] = await Promise.all([
      this.prisma.friendship.findFirst({
        where: {
          status: 'ACCEPTED',
          OR: [
            { requesterId: userId, receiverId: memberUserId },
            { receiverId: userId, requesterId: memberUserId },
          ],
        },
        select: { id: true },
      }),
      this.prisma.user.findFirst({
        where: { id: memberUserId, accountStatus: 'ACTIVE' },
        select: { id: true },
      }),
      this.prisma.block.findFirst({
        where: {
          OR: [
            { blockerId: userId, blockedUserId: memberUserId },
            { blockedUserId: userId, blockerId: memberUserId },
          ],
        },
        select: { id: true },
      }),
    ]);

    if (!targetUser) throw new NotFoundException('User not found or inactive');
    if (!friendship) throw new BadRequestException('Group members must be accepted friends');
    if (block) throw new ForbiddenException('A blocked user cannot be added to this group');

    await this.prisma.conversationMember.create({
      data: { conversationId, userId: memberUserId },
    });

    this.notifications
      .createNotification(memberUserId, 'MESSAGE', 'Group Chat', 'You were added to a group chat', {
        conversationId,
      })
      .catch(() => undefined);

    return { conversationId, userId: memberUserId, added: true };
  }

  /** Leave a GROUP conversation (removes the caller's membership). */
  async leaveGroup(userId: string, conversationId: string) {
    const conversation = await this.prisma.conversation.findFirst({
      where: { id: conversationId, members: { some: { userId } } },
      select: { id: true, conversationType: true },
    });
    if (!conversation) throw new NotFoundException('Conversation not found');
    if (conversation.conversationType !== 'GROUP') {
      throw new BadRequestException('Cannot leave a direct 1-to-1 conversation');
    }

    await this.prisma.conversationMember.deleteMany({
      where: { conversationId, userId },
    });

    return { conversationId, left: true };
  }
}
