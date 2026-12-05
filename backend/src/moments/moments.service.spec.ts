import { BadRequestException, ForbiddenException } from '@nestjs/common';
import { MomentsService } from './moments.service';
import { PrismaService } from '../common/prisma/prisma.service';

describe('MomentsService (24h friends-only stories)', () => {
  it('creates a 24h TEXT moment and rejects empty text or foreign media', async () => {
    const createMock = jest.fn().mockImplementation(async ({ data }) => ({
      id: 'm1',
      userId: data.userId,
      kind: data.kind,
      text: data.text,
      mediaId: data.mediaId,
      createdAt: new Date(),
      expiresAt: data.expiresAt,
      user: { id: 'u1', username: 'ahmed', displayName: 'Ahmed', profile: null },
      _count: { views: 0 },
    }));

    const prisma = {
      media: { findUnique: jest.fn().mockResolvedValue({ id: 'med-1', ownerId: 'someone-else' }) },
      moment: { create: createMock },
    } as unknown as PrismaService;

    const service = new MomentsService(prisma);

    await expect(service.create('u1', { kind: 'TEXT', text: '   ' })).rejects.toBeInstanceOf(
      BadRequestException,
    );
    await expect(
      service.create('u1', { kind: 'IMAGE', mediaId: 'med-1' }),
    ).rejects.toBeInstanceOf(BadRequestException);

    const created = await service.create('u1', { kind: 'TEXT', text: 'Hello Hologram!' });
    expect(created.mine).toBe(true);
    expect(created.text).toBe('Hello Hologram!');
    const ttlHours = (created.expiresAt.getTime() - created.createdAt.getTime()) / 3_600_000;
    expect(ttlHours).toBeGreaterThan(23.5);
    expect(ttlHours).toBeLessThanOrEqual(24.5);
  });

  it('lists only unexpired moments from self and accepted friends with viewedByMe flag', async () => {
    const now = new Date();
    const future = new Date(Date.now() + 3_600_000);
    const findManyMoments = jest.fn().mockResolvedValue([
      {
        id: 'm1',
        userId: 'u2',
        kind: 'TEXT',
        text: 'Friend story',
        mediaId: null,
        createdAt: now,
        expiresAt: future,
        user: { id: 'u2', username: 'sara', displayName: 'Sara', profile: null },
        _count: { views: 2 },
      },
    ]);

    const prisma = {
      friendship: {
        findMany: jest.fn().mockResolvedValue([{ requesterId: 'u1', receiverId: 'u2' }]),
      },
      moment: { findMany: findManyMoments },
      momentView: { findMany: jest.fn().mockResolvedValue([{ momentId: 'm1' }]) },
    } as unknown as PrismaService;

    const service = new MomentsService(prisma);
    const feed = await service.list('u1');

    expect(feed).toHaveLength(1);
    expect(feed[0].viewedByMe).toBe(true);
    expect(feed[0].viewersCount).toBe(2);
    expect(findManyMoments).toHaveBeenCalledWith(
      expect.objectContaining({
        where: expect.objectContaining({
          userId: { in: ['u1', 'u2'] },
          expiresAt: { gt: expect.any(Date) },
        }),
      }),
    );
  });

  it('blocks non-friends from viewing a moment and blocks non-authors from deleting', async () => {
    const prisma = {
      friendship: { findMany: jest.fn().mockResolvedValue([]) },
      moment: {
        findUnique: jest.fn().mockResolvedValue({
          id: 'm2',
          userId: 'u-stranger',
          expiresAt: new Date(Date.now() + 3_600_000),
        }),
        delete: jest.fn(),
      },
      momentView: { upsert: jest.fn() },
    } as unknown as PrismaService;

    const service = new MomentsService(prisma);
    await expect(service.view('u1', 'm2')).rejects.toBeInstanceOf(ForbiddenException);
    await expect(service.remove('u1', 'm2')).rejects.toBeInstanceOf(ForbiddenException);
  });
});
