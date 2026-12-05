import { BadRequestException, NotFoundException } from '@nestjs/common';
import { MessagesService } from './messages.service';
import { PrismaService } from '../common/prisma/prisma.service';
import { NotificationsService } from '../notifications/notifications.service';

function makeMessagesService(prismaMock: any) {
  const notifications = {
    createNotification: jest.fn().mockResolvedValue(undefined),
  } as unknown as NotificationsService;
  return {
    service: new MessagesService(prismaMock as PrismaService, notifications),
    notifications,
  };
}

describe('MessagesService (3+ participant group conversations)', () => {
  it('creates a GROUP conversation for 3+ accepted friends and rejects non-friends', async () => {
    const createMock = jest.fn().mockResolvedValue({
      id: 'conv-group-1',
      conversationType: 'GROUP',
      members: [{ userId: 'u1' }, { userId: 'u2' }, { userId: 'u3' }],
    });

    const prisma = {
      friendship: {
        findMany: jest.fn().mockResolvedValue([
          { requesterId: 'u1', receiverId: 'u2' },
          { requesterId: 'u3', receiverId: 'u1' },
        ]),
      },
      user: {
        findMany: jest.fn().mockResolvedValue([{ id: 'u2' }, { id: 'u3' }]),
      },
      block: {
        findMany: jest.fn().mockResolvedValue([]),
      },
      conversation: { create: createMock },
    };

    const { service } = makeMessagesService(prisma);
    const group = await service.createConversation('u1', {
      groupMemberIds: ['u2', 'u3'],
    });

    expect(group.conversationType).toBe('GROUP');
    expect(createMock).toHaveBeenCalledWith(
      expect.objectContaining({
        data: expect.objectContaining({
          conversationType: 'GROUP',
          members: { create: [{ userId: 'u1' }, { userId: 'u2' }, { userId: 'u3' }] },
        }),
      }),
    );

    // Reject if a requested member is not an accepted friend
    prisma.friendship.findMany = jest
      .fn()
      .mockResolvedValue([{ requesterId: 'u1', receiverId: 'u2' }]);
    await expect(
      service.createConversation('u1', { groupMemberIds: ['u2', 'u3'] }),
    ).rejects.toBeInstanceOf(BadRequestException);
  });

  it('fans out MESSAGE notifications to ALL other group participants on sendMessage', async () => {
    const prisma = {
      conversation: {
        findUnique: jest.fn().mockResolvedValue({
          id: 'conv-group-1',
          conversationType: 'GROUP',
          members: [{ userId: 'u1' }, { userId: 'u2' }, { userId: 'u3' }, { userId: 'u4' }],
        }),
        update: jest.fn().mockResolvedValue({}),
      },
      message: {
        create: jest.fn().mockResolvedValue({
          id: 'msg-1',
          conversationId: 'conv-group-1',
          senderId: 'u1',
          sender: { id: 'u1', username: 'ahmed', displayName: 'Ahmed' },
        }),
      },
      conversationMember: {
        findFirst: jest
          .fn()
          .mockResolvedValue({ id: 'cm-1', conversationId: 'conv-group-1', userId: 'u1' }),
        findMany: jest
          .fn()
          .mockResolvedValue([{ userId: 'u2' }, { userId: 'u3' }, { userId: 'u4' }]),
      },
    };

    const { service, notifications } = makeMessagesService(prisma);
    await service.sendMessage('u1', 'conv-group-1', {
      messageType: 'TEXT' as any,
      content: 'Hello hologram team!',
    });

    expect(notifications.createNotification).toHaveBeenCalledTimes(3);
    expect(notifications.createNotification).toHaveBeenCalledWith(
      'u2',
      'MESSAGE',
      'Ahmed',
      'Hello hologram team!',
      { conversationId: 'conv-group-1', messageId: 'msg-1' },
    );
    expect(notifications.createNotification).toHaveBeenCalledWith(
      'u3',
      'MESSAGE',
      'Ahmed',
      'Hello hologram team!',
      { conversationId: 'conv-group-1', messageId: 'msg-1' },
    );
    expect(notifications.createNotification).toHaveBeenCalledWith(
      'u4',
      'MESSAGE',
      'Ahmed',
      'Hello hologram team!',
      { conversationId: 'conv-group-1', messageId: 'msg-1' },
    );
  });

  it('returns members array and memberCount in getConversations for group chats', async () => {
    const prisma = {
      message: {
        findMany: jest.fn().mockResolvedValue([]),
        updateMany: jest.fn().mockResolvedValue({ count: 0 }),
        groupBy: jest.fn().mockResolvedValue([]),
      },
      conversationMember: {
        findMany: jest.fn().mockResolvedValue([]),
      },
      conversation: {
        findMany: jest.fn().mockResolvedValue([
          {
            id: 'conv-group-1',
            conversationType: 'GROUP',
            createdAt: new Date(),
            updatedAt: new Date(),
            members: [
              { userId: 'u1', user: { id: 'u1', username: 'ahmed' } },
              { userId: 'u2', user: { id: 'u2', username: 'sara' } },
              { userId: 'u3', user: { id: 'u3', username: 'omar' } },
            ],
            messages: [],
          },
        ]),
      },
      memberNickname: {
        findMany: jest.fn().mockResolvedValue([]),
      },
    };

    const { service } = makeMessagesService(prisma);
    const list = await service.getConversations('u1');

    expect(list).toHaveLength(1);
    expect(list[0].conversationType).toBe('GROUP');
    expect(list[0].memberCount).toBe(3);
    expect(list[0].members).toHaveLength(3);
    expect(list[0].otherUser).toEqual({ id: 'u2', username: 'sara' });
  });

  it('supports adding an accepted friend and leaving a GROUP conversation', async () => {
    const createMember = jest.fn().mockResolvedValue({ id: 'cm-4' });
    const deleteMember = jest.fn().mockResolvedValue({ count: 1 });
    const prisma = {
      conversation: {
        findFirst: jest.fn().mockResolvedValue({
          id: 'conv-group-1',
          conversationType: 'GROUP',
          members: [{ userId: 'u1' }, { userId: 'u2' }, { userId: 'u3' }],
        }),
      },
      friendship: { findFirst: jest.fn().mockResolvedValue({ id: 'fr-1' }) },
      user: { findFirst: jest.fn().mockResolvedValue({ id: 'u4' }) },
      block: { findFirst: jest.fn().mockResolvedValue(null) },
      conversationMember: { create: createMember, deleteMany: deleteMember },
    };

    const { service, notifications } = makeMessagesService(prisma);
    const added = await service.addGroupMember('u1', 'conv-group-1', 'u4');
    expect(added).toEqual({ conversationId: 'conv-group-1', userId: 'u4', added: true });
    expect(createMember).toHaveBeenCalledWith({
      data: { conversationId: 'conv-group-1', userId: 'u4' },
    });
    expect(notifications.createNotification).toHaveBeenCalledTimes(1);

    const left = await service.leaveGroup('u1', 'conv-group-1');
    expect(left).toEqual({ conversationId: 'conv-group-1', left: true });
    expect(deleteMember).toHaveBeenCalledWith({
      where: { conversationId: 'conv-group-1', userId: 'u1' },
    });

    // Reject leaving a non-existent conversation
    prisma.conversation.findFirst = jest.fn().mockResolvedValue(null);
    await expect(service.leaveGroup('u1', 'missing')).rejects.toBeInstanceOf(NotFoundException);
  });
});
