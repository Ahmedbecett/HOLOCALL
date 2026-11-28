import {
  Injectable,
  NotFoundException,
  BadRequestException,
  Logger,
  ForbiddenException,
} from '@nestjs/common';
import * as crypto from 'crypto';
import { v4 as uuidv4 } from 'uuid';
import { PrismaService } from '../common/prisma/prisma.service';
import { NotificationsService } from '../notifications/notifications.service';
import { CreateCallDto } from './dto/create-call.dto';

@Injectable()
export class CallsService {
  private readonly logger = new Logger(CallsService.name);

  constructor(
    private readonly prisma: PrismaService,
    private readonly notifications: NotificationsService,
  ) {}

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

    if (!friendship) {
      throw new BadRequestException('Users must be friends to call each other');
    }

    // Guard against multiple parallel ringing calls between the same pair
    const activeCall = await this.prisma.call.findFirst({
      where: {
        callerId,
        receiverId: dto.receiverId,
        status: { in: ['INITIATED', 'RINGING', 'CONNECTED'] },
      },
    });

    if (activeCall) {
      throw new BadRequestException('A call between you two is already active');
    }

    // Create call record (startedAt is set when the call is ANSWERED)
    const call = await this.prisma.call.create({
      data: {
        callerId,
        receiverId: dto.receiverId,
        callType: dto.callType,
        status: 'RINGING',
      },
    });

    // Create session token for the caller
    const sessionToken = uuidv4();
    const sessionTokenHash = crypto.createHash('sha256').update(sessionToken).digest('hex');

    const session = await this.prisma.callSession.create({
      data: {
        callId: call.id,
        userId: callerId,
        sessionTokenHash,
        connectionState: 'new',
        expiresAt: new Date(Date.now() + 4 * 60 * 60 * 1000), // 4 hours
      },
    });

    this.logger.log(`Call initiated: ${call.id} from ${callerId} to ${dto.receiverId}`);

    // Persist + push an INCOMING_CALL notification to the receiver
    // (FCM via ADC; data payload carries callId + callType for the call screen).
    await this.notifications.createIncomingCallNotification(
      dto.receiverId,
      callerId,
      call.id,
      caller.displayName || caller.username,
      dto.callType,
    );

    return {
      callId: call.id,
      sessionId: session.id,
      sessionToken,
      callType: call.callType,
      status: call.status,
    };
  }

  async acceptCall(userId: string, callId: string) {
    const call = await this.prisma.call.findUnique({
      where: { id: callId },
    });

    if (!call) {
      throw new NotFoundException('Call not found');
    }

    if (call.receiverId !== userId) {
      throw new ForbiddenException('Not authorized to accept this call');
    }

    if (call.status !== 'RINGING' && call.status !== 'INITIATED') {
      throw new BadRequestException('Call is not in a state that can be accepted');
    }

    // Create session for receiver
    const sessionToken = uuidv4();
    const sessionTokenHash = crypto.createHash('sha256').update(sessionToken).digest('hex');

    await this.prisma.callSession.create({
      data: {
        callId: call.id,
        userId,
        sessionTokenHash,
        connectionState: 'new',
        expiresAt: new Date(Date.now() + 4 * 60 * 60 * 1000),
      },
    });

    // Update call
    const updatedCall = await this.prisma.call.update({
      where: { id: callId },
      data: {
        status: 'CONNECTED',
        startedAt: new Date(),
        answeredAt: new Date(),
      },
    });

    this.logger.log(`Call accepted: ${callId}`);

    return {
      callId: updatedCall.id,
      status: updatedCall.status,
      answeredAt: updatedCall.answeredAt,
      startedAt: updatedCall.startedAt,
    };
  }

  async rejectCall(userId: string, callId: string) {
    const call = await this.prisma.call.findUnique({
      where: { id: callId },
    });

    if (!call) {
      throw new NotFoundException('Call not found');
    }

    if (call.receiverId !== userId) {
      throw new ForbiddenException('Not authorized to reject this call');
    }

    if (call.status === 'CONNECTED') {
      throw new BadRequestException('Call already connected — use end instead');
    }

    if (call.status === 'REJECTED' || call.status === 'ENDED') {
      return; // idempotent
    }

    await this.prisma.call.update({
      where: { id: callId },
      data: {
        status: 'REJECTED',
        endedAt: new Date(),
        endReason: 'USER_ENDED',
      },
    });

    this.logger.log(`Call rejected: ${callId}`);
  }

  async endCall(userId: string, callId: string) {
    const call = await this.prisma.call.findUnique({
      where: { id: callId },
    });

    if (!call) {
      throw new NotFoundException('Call not found');
    }

    if (call.callerId !== userId && call.receiverId !== userId) {
      throw new ForbiddenException('Not authorized to end this call');
    }

    if (call.status === 'ENDED' || call.status === 'REJECTED') {
      return; // idempotent
    }

    // A ringing call ended by the caller = missed call for the receiver.
    const wasNeverAnswered = call.status === 'RINGING' || call.status === 'INITIATED';

    await this.prisma.call.update({
      where: { id: callId },
      data: {
        status: 'ENDED',
        endedAt: new Date(),
        endReason: wasNeverAnswered ? 'TIMEOUT' : 'USER_ENDED',
      },
    });

    // Cleanup sessions
    await this.prisma.callSession.updateMany({
      where: { callId },
      data: { connectionState: 'closed' },
    });

    if (wasNeverAnswered) {
      const caller = await this.prisma.user.findUnique({
        where: { id: call.callerId },
        select: { displayName: true, username: true },
      });

      if (call.receiverId === userId && call.callerId !== userId) {
        // receiver cancelled while ringing — notify caller
        await this.notifications.createMissedCallNotification(
          call.callerId,
          call.receiverId,
          await this.displayNameOf(call.receiverId),
        );
      } else if (caller) {
        await this.notifications.createMissedCallNotification(
          call.receiverId,
          call.callerId,
          caller.displayName || caller.username,
        );
      }
    }

    this.logger.log(`Call ended: ${callId}`);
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
