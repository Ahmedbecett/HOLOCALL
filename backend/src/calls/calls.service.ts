import {
  Injectable,
  NotFoundException,
  BadRequestException,
  Logger,
  ForbiddenException,
} from '@nestjs/common';
import * as crypto from 'crypto';
import { CallStatus } from '@prisma/client';
import { v4 as uuidv4 } from 'uuid';
import { PrismaService } from '../common/prisma/prisma.service';
import { NotificationsService } from '../notifications/notifications.service';
import { CreateCallDto } from './dto/create-call.dto';

/**
 * Statuses during which a call is still "live" (can be ended / timed out).
 * Typed explicitly: a bare `[CallStatus.A, CallStatus.B].includes(status)` infers a
 * literal tuple, and `.includes` then rejects the wider `CallStatus` union at compile
 * time (TS2345) — which broke `nest build`, the jest suite and the Vercel deploy.
 */
const ACTIVE_CALL_STATUSES: CallStatus[] = [
  CallStatus.INITIATED,
  CallStatus.RINGING,
  CallStatus.CONNECTED,
];

/** Statuses that mean "not answered yet" (ring timeout / missed handling). */
const UNANSWERED_CALL_STATUSES: CallStatus[] = [CallStatus.INITIATED, CallStatus.RINGING];

/** How long an unanswered call keeps ringing (seconds). */
const RING_TTL_SECONDS = 45;

/**
 * A CONNECTED call with no activity for this long is considered abandoned
 * (phone died, app killed, network gone). Without this, a single crashed call
 * blocked BOTH users from ever calling again — the app only said
 * "you or the person you are calling is already in another call" forever.
 */
const CONNECTED_TTL_MINUTES = 20;

@Injectable()
export class CallsService {
  private readonly logger = new Logger(CallsService.name);

  constructor(
    private readonly prisma: PrismaService,
    private readonly notifications: NotificationsService,
  ) {}

  /**
   * Close calls that were abandoned without an end event.
   *
   * Real-world cause of "already in another call": the ringing phone was
   * killed, the network dropped, or an older build never called /calls/:id/end.
   * The row stayed RINGING/CONNECTED forever, so every later call between
   * those two people was rejected by the active-call guard.
   *
   * Safe and additive: it only touches rows that are already older than the
   * ring/connection window, never deletes anything.
   */
  async expireStaleCalls(): Promise<{ missed: number; ended: number }> {
    const now = Date.now();
    const ringCutoff = new Date(now - RING_TTL_SECONDS * 1000);
    const connectedCutoff = new Date(now - CONNECTED_TTL_MINUTES * 60 * 1000);
    const [missed, ended] = await Promise.all([
      this.prisma.call.updateMany({
        where: { status: { in: UNANSWERED_CALL_STATUSES }, createdAt: { lt: ringCutoff } },
        data: { status: 'MISSED', endedAt: new Date(), endReason: 'TIMEOUT' },
      }),
      this.prisma.call.updateMany({
        where: { status: 'CONNECTED', createdAt: { lt: connectedCutoff } },
        data: { status: 'ENDED', endedAt: new Date(), endReason: 'NETWORK_ERROR' },
      }),
    ]);
    if (missed.count || ended.count) {
      this.logger.log(`Swept abandoned calls: ${missed.count} missed, ${ended.count} ended`);
    }
    return { missed: missed.count, ended: ended.count };
  }

  async createCall(callerId: string, dto: CreateCallDto) {
    if (callerId === dto.receiverId) {
      throw new BadRequestException('Cannot call yourself');
    }

    // Validate receiver exists and is active
    const [receiver, caller] = await Promise.all([
      this.prisma.user.findUnique({ where: { id: dto.receiverId } }),
      this.prisma.user.findUnique({ where: { id: callerId } }),
    ]);

    if (!receiver || receiver.accountStatus !== 'ACTIVE') {
      throw new NotFoundException('Receiver not found or inactive');
    }
    if (!caller || caller.accountStatus !== 'ACTIVE') {
      throw new ForbiddenException('Caller account is not active');
    }

    // Check if blocked (either direction)
    const block = await this.prisma.block.findFirst({
      where: {
        OR: [
          { blockerId: dto.receiverId, blockedUserId: callerId },
          { blockerId: callerId, blockedUserId: dto.receiverId },
        ],
      },
    });

    if (block) {
      throw new ForbiddenException('Cannot call this user');
    }

    // Always release abandoned calls first, otherwise one crashed app blocks
    // every future call between these two accounts.
    await this.expireStaleCalls().catch((error: unknown) =>
      this.logger.warn(`Stale-call sweep failed: ${(error as Error).message}`),
    );

    // Check if they are friends
    const friendship = await this.prisma.friendship.findFirst({
      where: {
        status: 'ACCEPTED',
        OR: [
          { requesterId: callerId, receiverId: dto.receiverId },
          { requesterId: dto.receiverId, receiverId: callerId },
        ],
      },
    });

    // Calling is allowed for accepted friends OR for people who already share
    // a DIRECT conversation. Before, a user who could chat with someone but
    // had not completed the friend request got a 400 the app never displayed,
    // so the voice/video buttons looked broken.
    if (!friendship) {
      const sharedDm = await this.prisma.conversation.findFirst({
        where: {
          conversationType: 'DIRECT',
          AND: [
            { members: { some: { userId: callerId } } },
            { members: { some: { userId: dto.receiverId } } },
          ],
        },
        select: { id: true },
      });
      if (!sharedDm) {
        throw new BadRequestException('Users must be friends to call each other');
      }
    }

    const callerName = caller.displayName || caller.username;
    // The database keeps its three stable CallType enum values. Older Android
    // clients send STANDARD and the AR UI is a presentation mode on top of the
    // hologram transport, so normalize them before persistence.
    const storedCallType =
      dto.callType === 'STANDARD' ? 'VIDEO' : dto.callType === 'AR' ? 'HOLOGRAM' : dto.callType;

    // Serialize the active-call check and creation. Block overlapping calls
    // for either participant, not only duplicate calls between this pair.
    const participants = [callerId, dto.receiverId];
    const activeCallWhere = {
      OR: [{ callerId: { in: participants } }, { receiverId: { in: participants } }],
      status: { in: ACTIVE_CALL_STATUSES },
    };
    const sessionToken = uuidv4();
    const sessionTokenHash = crypto.createHash('sha256').update(sessionToken).digest('hex');

    const created = await this.prisma
      .$transaction(
        async (tx) => {
          const activeCall = await tx.call.findFirst({
            where: activeCallWhere,
            select: { id: true },
          });
          if (activeCall) {
            throw new BadRequestException({
              code: 'CALL_ALREADY_ACTIVE',
              message: 'You or the person you are calling is already in another call',
              userMessage: 'أحدكما في مكالمة أخرى الآن — أنهِ المكالمة الحالية ثم أعد المحاولة',
            });
          }

          const call = await tx.call.create({
            data: {
              callerId,
              receiverId: dto.receiverId,
              callType: storedCallType,
              status: 'RINGING',
            },
          });
          const session = await tx.callSession.create({
            data: {
              callId: call.id,
              userId: callerId,
              sessionTokenHash,
              connectionState: 'new',
              expiresAt: new Date(Date.now() + 4 * 60 * 60 * 1000),
            },
          });
          const notification = await tx.notification.create({
            data: {
              userId: dto.receiverId,
              notificationType: 'INCOMING_CALL',
              title: `Incoming call from ${callerName}`,
              body: `${callerName} is calling you`,
              payload: { callId: call.id, callerId, callerName, callType: dto.callType },
            },
          });
          return { call, session, notification };
        },
        { isolationLevel: 'Serializable' },
      )
      .catch(async (error: unknown) => {
        // PostgreSQL may abort one serializable transaction in a race. Turn
        // that conflict into the same actionable response as the normal guard.
        const code =
          typeof error === 'object' && error !== null && 'code' in error
            ? (error as { code?: unknown }).code
            : undefined;
        if (code === 'P2034') {
          const activeCall = await this.prisma.call.findFirst({
            where: activeCallWhere,
            select: { id: true },
          });
          if (activeCall)
            throw new BadRequestException({
              code: 'CALL_ALREADY_ACTIVE',
              message: 'You or the person you are calling is already in another call',
              userMessage: 'أحدكما في مكالمة أخرى الآن — أنهِ المكالمة الحالية ثم أعد المحاولة',
            });
        }
        throw error;
      });

    const { call, session, notification } = created;
    this.logger.log(`Call initiated: ${call.id} from ${callerId} to ${dto.receiverId}`);
    // The call, caller session and incoming notification are one DB commit;
    // push delivery is best-effort and cannot leave a half-created call.
    this.notifications.deliverPersistedNotification(dto.receiverId, notification);

    return {
      callId: call.id,
      sessionId: session.id,
      sessionToken,
      callType: dto.callType,
      status: call.status,
    };
  }

  async acceptCall(userId: string, callId: string) {
    const sessionTokenHash = crypto.createHash('sha256').update(uuidv4()).digest('hex');

    const accepted = await this.prisma
      .$transaction(
        async (tx) => {
          const call = await tx.call.findUnique({ where: { id: callId } });
          if (!call) throw new NotFoundException('Call not found');
          if (call.receiverId !== userId) {
            throw new ForbiddenException('Not authorized to accept this call');
          }
          if (call.status === CallStatus.CONNECTED) {
            const existingSession = await tx.callSession.findFirst({
              where: {
                callId,
                userId,
                connectionState: { not: 'closed' },
                expiresAt: { gt: new Date() },
              },
            });
            if (existingSession) return { call, session: existingSession };
            throw new BadRequestException('Call is connected on another session');
          }

          const otherActiveCall = await tx.call.findFirst({
            where: {
              id: { not: callId },
              OR: [{ callerId: userId }, { receiverId: userId }],
              status: { in: ACTIVE_CALL_STATUSES },
            },
            select: { id: true },
          });
          if (otherActiveCall) throw new BadRequestException('You are already in another call');

          const now = new Date();
          const claim = await tx.call.updateMany({
            where: {
              id: callId,
              receiverId: userId,
              status: { in: UNANSWERED_CALL_STATUSES },
            },
            data: { status: CallStatus.CONNECTED, startedAt: now, answeredAt: now },
          });
          if (claim.count !== 1) {
            throw new BadRequestException('Call is no longer waiting to be accepted');
          }

          const updatedCall = await tx.call.findUnique({ where: { id: callId } });
          if (!updatedCall) throw new NotFoundException('Call not found');
          const session = await tx.callSession.create({
            data: {
              callId,
              userId,
              sessionTokenHash,
              connectionState: 'new',
              expiresAt: new Date(Date.now() + 4 * 60 * 60 * 1000),
            },
          });
          return { call: updatedCall, session };
        },
        { isolationLevel: 'Serializable' },
      )
      .catch(async (error: unknown) => {
        const code =
          typeof error === 'object' && error !== null && 'code' in error
            ? (error as { code?: unknown }).code
            : undefined;
        if (code === 'P2034') {
          const current = await this.prisma.call.findUnique({ where: { id: callId } });
          if (current?.status === CallStatus.CONNECTED) {
            const existingSession = await this.prisma.callSession.findFirst({
              where: {
                callId,
                userId,
                connectionState: { not: 'closed' },
                expiresAt: { gt: new Date() },
              },
            });
            if (existingSession) return { call: current, session: existingSession };
          }
          throw new BadRequestException('Call state changed while accepting; please try again');
        }
        throw error;
      });

    this.logger.log(`Call accepted: ${callId} (session=${accepted.session.id})`);
    return {
      callId: accepted.call.id,
      status: accepted.call.status,
      answeredAt: accepted.call.answeredAt,
      startedAt: accepted.call.startedAt,
    };
  }

  async rejectCall(userId: string, callId: string) {
    const rejected = await this.prisma
      .$transaction(
        async (tx) => {
          const call = await tx.call.findUnique({ where: { id: callId } });
          if (!call) throw new NotFoundException('Call not found');
          if (call.receiverId !== userId) {
            throw new ForbiddenException('Not authorized to reject this call');
          }
          if (call.status === CallStatus.REJECTED || call.status === CallStatus.ENDED) return false;
          if (call.status === CallStatus.CONNECTED) {
            throw new BadRequestException('Call already connected — use end instead');
          }

          const update = await tx.call.updateMany({
            where: {
              id: callId,
              receiverId: userId,
              status: { in: UNANSWERED_CALL_STATUSES },
            },
            data: { status: CallStatus.REJECTED, endedAt: new Date(), endReason: 'USER_ENDED' },
          });
          if (update.count !== 1) return false;
          await tx.callSession.updateMany({
            where: { callId },
            data: { connectionState: 'closed' },
          });
          return true;
        },
        { isolationLevel: 'Serializable' },
      )
      .catch(async (error: unknown) => {
        const code =
          typeof error === 'object' && error !== null && 'code' in error
            ? (error as { code?: unknown }).code
            : undefined;
        if (code === 'P2034') {
          const current = await this.prisma.call.findUnique({
            where: { id: callId },
            select: { status: true },
          });
          if (current?.status === CallStatus.REJECTED || current?.status === CallStatus.ENDED)
            return false;
          if (current?.status === CallStatus.CONNECTED) {
            throw new BadRequestException('Call already connected — use end instead');
          }
          throw new BadRequestException('Call state changed while declining; please try again');
        }
        throw error;
      });

    if (rejected) this.logger.log(`Call rejected: ${callId}`);
  }

  async endCall(userId: string, callId: string) {
    const ended = await this.prisma
      .$transaction(
        async (tx) => {
          const call = await tx.call.findUnique({ where: { id: callId } });
          if (!call) throw new NotFoundException('Call not found');
          if (call.callerId !== userId && call.receiverId !== userId) {
            throw new ForbiddenException('Not authorized to end this call');
          }
          if (!ACTIVE_CALL_STATUSES.includes(call.status)) {
            return null;
          }

          const wasNeverAnswered = UNANSWERED_CALL_STATUSES.includes(call.status);
          const update = await tx.call.updateMany({
            where: {
              id: callId,
              status: { in: ACTIVE_CALL_STATUSES },
            },
            data: {
              status: CallStatus.ENDED,
              endedAt: new Date(),
              endReason: wasNeverAnswered ? 'TIMEOUT' : 'USER_ENDED',
            },
          });
          if (update.count !== 1) return null;
          await tx.callSession.updateMany({
            where: { callId },
            data: { connectionState: 'closed' },
          });
          return { call, wasNeverAnswered };
        },
        { isolationLevel: 'Serializable' },
      )
      .catch(async (error: unknown) => {
        const code =
          typeof error === 'object' && error !== null && 'code' in error
            ? (error as { code?: unknown }).code
            : undefined;
        if (code === 'P2034') {
          const current = await this.prisma.call.findUnique({
            where: { id: callId },
            select: { status: true },
          });
          if (current && !ACTIVE_CALL_STATUSES.includes(current.status)) {
            return null;
          }
          throw new BadRequestException('Call state changed while ending; please try again');
        }
        throw error;
      });

    if (!ended) return; // Idempotent; concurrent REST/socket hangups notify once.
    this.logger.log(`Call ended: ${callId}`);

    if (ended.wasNeverAnswered) {
      const caller = await this.prisma.user.findUnique({
        where: { id: ended.call.callerId },
        select: { displayName: true, username: true },
      });

      if (ended.call.receiverId === userId && ended.call.callerId !== userId) {
        await this.notifications.createMissedCallNotification(
          ended.call.callerId,
          ended.call.receiverId,
          await this.displayNameOf(ended.call.receiverId),
        );
      } else if (caller) {
        await this.notifications.createMissedCallNotification(
          ended.call.receiverId,
          ended.call.callerId,
          caller.displayName || caller.username,
        );
      }
    }
  }

  /**
   * The call currently ringing for this user, if one exists.
   *
   * Only unanswered calls created in the last RING_TTL_SECONDS are returned, so
   * a stale row can never ring a phone minutes later.
   */
  async getIncomingCall(userId: string) {
    const since = new Date(Date.now() - RING_TTL_SECONDS * 1000);
    const call = await this.prisma.call.findFirst({
      where: {
        receiverId: userId,
        status: { in: UNANSWERED_CALL_STATUSES },
        createdAt: { gte: since },
      },
      include: {
        caller: { select: { id: true, username: true, displayName: true } },
      },
      orderBy: { createdAt: 'desc' },
    });

    if (!call) return { call: null };

    return {
      call: {
        callId: call.id,
        callType: call.callType,
        status: call.status,
        createdAt: call.createdAt,
        callerId: call.callerId,
        callerName: call.caller.displayName || call.caller.username,
      },
    };
  }

  async getCallHistory(userId: string, page: number = 1, limit: number = 20) {
    const skip = (page - 1) * limit;

    const calls = await this.prisma.call.findMany({
      where: {
        OR: [{ callerId: userId }, { receiverId: userId }],
      },
      include: {
        caller: { select: { id: true, username: true, displayName: true } },
        receiver: { select: { id: true, username: true, displayName: true } },
      },
      skip,
      take: limit,
      orderBy: { createdAt: 'desc' },
    });

    const total = await this.prisma.call.count({
      where: {
        OR: [{ callerId: userId }, { receiverId: userId }],
      },
    });

    return {
      items: calls,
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

  async getCallById(callId: string, userId: string) {
    const call = await this.prisma.call.findUnique({
      where: { id: callId },
      include: {
        caller: { select: { id: true, username: true, displayName: true } },
        receiver: { select: { id: true, username: true, displayName: true } },
        sessions: true,
      },
    });

    if (!call) {
      throw new NotFoundException('Call not found');
    }

    if (call.callerId !== userId && call.receiverId !== userId) {
      throw new ForbiddenException('Not authorized');
    }

    return call;
  }

  private async displayNameOf(userId: string): Promise<string> {
    const u = await this.prisma.user.findUnique({
      where: { id: userId },
      select: { displayName: true, username: true },
    });
    return u?.displayName || u?.username || 'HOLOCALL user';
  }
}
