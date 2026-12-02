import { ForbiddenException, Injectable, NotFoundException } from '@nestjs/common';
import { PrismaService } from '../common/prisma/prisma.service';

/**
 * HOLO Rooms (stage E) — persistent group voice rooms.
 *
 * Real backend, no mocks: rooms + participants live in Postgres; live audio
 * itself stays on the existing WebRTC/signaling pipeline (socket channels
 * room:<id> via the signaling gateway). REST here covers the lifecycle:
 * create → list → join → (speak/mute) → leave → end.
 */
@Injectable()
export class RoomsService {
  constructor(private readonly prisma: PrismaService) {}

  async create(userId: string, dto: { name: string; topic?: string; maxSpeakers?: number }) {
    const room = await this.prisma.room.create({
      data: {
        name: dto.name.trim(),
        topic: dto.topic?.trim() || null,
        hostId: userId,
        maxSpeakers: dto.maxSpeakers ?? 8,
      },
    });
    await this.prisma.roomParticipant.create({
      data: { roomId: room.id, userId, role: 'host', muted: false },
    });
    return { ...room, participants: [{ userId, role: 'host', muted: false }] };
  }

  async list(userId: string, mineOnly: boolean) {
    const rooms = await this.prisma.room.findMany({
      where: {
        isActive: true,
        ...(mineOnly ? { hostId: userId } : {}),
      },
      orderBy: { createdAt: 'desc' },
      take: 50,
      include: {
        host: { select: { id: true, username: true, displayName: true } },
        participants: {
          where: { leftAt: null },
          select: {
            userId: true,
            role: true,
            muted: true,
            user: { select: { id: true, username: true, displayName: true } },
          },
        },
      },
    });
    return rooms.map((r) => ({ ...r, participantCount: r.participants.length }));
  }

  async getRoom(userId: string, roomId: string) {
    const room = await this.prisma.room.findUnique({
      where: { id: roomId },
      include: {
        host: { select: { id: true, username: true, displayName: true } },
        participants: {
          where: { leftAt: null },
          select: {
            userId: true,
            role: true,
            muted: true,
            joinedAt: true,
            user: { select: { id: true, username: true, displayName: true } },
          },
        },
      },
    });
    if (!room) throw new NotFoundException('Room not found');
    return { ...room, isHost: room.hostId === userId, participantCount: room.participants.length };
  }

  async join(userId: string, roomId: string) {
    const room = await this.prisma.room.findUnique({ where: { id: roomId } });
    if (!room || !room.isActive) throw new NotFoundException('Room not found or ended');
    const activeSpeakers = await this.prisma.roomParticipant.count({
      where: { roomId, leftAt: null, role: { in: ['host', 'speaker'] } },
    });
    const isHost = room.hostId === userId;
    const role = isHost ? 'host' : activeSpeakers < room.maxSpeakers ? 'speaker' : 'listener';
    const participant = await this.prisma.roomParticipant.upsert({
      where: { roomId_userId: { roomId, userId } },
      create: { roomId, userId, role },
      update: { leftAt: null, role, joinedAt: new Date() },
    });
    return {
      room: { id: room.id, name: room.name, topic: room.topic, hostId: room.hostId },
      participant,
      role,
    };
  }

  async leave(userId: string, roomId: string) {
    const res = await this.prisma.roomParticipant.updateMany({
      where: { roomId, userId, leftAt: null },
      data: { leftAt: new Date() },
    });
    if (res.count === 0) throw new NotFoundException('Not in this room');
    return { ok: true };
  }

  async setMuted(userId: string, roomId: string, muted: boolean, targetUserId?: string) {
    const room = await this.prisma.room.findUnique({ where: { id: roomId } });
    if (!room || !room.isActive) throw new NotFoundException('Room not found or ended');
    const target = targetUserId && targetUserId !== userId ? targetUserId : userId;
    if (target !== userId && room.hostId !== userId) {
      throw new ForbiddenException('Only the host can mute others');
    }
    await this.prisma.roomParticipant.updateMany({
      where: { roomId, userId: target, leftAt: null },
      data: { muted },
    });
    return { ok: true, userId: target, muted };
  }

  async end(userId: string, roomId: string) {
    const room = await this.prisma.room.findUnique({ where: { id: roomId } });
    if (!room) throw new NotFoundException('Room not found');
    if (room.hostId !== userId) throw new ForbiddenException('Only the host can end the room');
    await this.prisma.$transaction([
      this.prisma.room.update({
        where: { id: roomId },
        data: { isActive: false, endedAt: new Date() },
      }),
      this.prisma.roomParticipant.updateMany({
        where: { roomId, leftAt: null },
        data: { leftAt: new Date() },
      }),
    ]);
    return { ok: true, ended: true };
  }
}
