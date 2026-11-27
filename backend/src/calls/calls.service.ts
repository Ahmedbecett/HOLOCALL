import { Injectable, NotFoundException, BadRequestException, Logger, ForbiddenException } from '@nestjs/common';
import { InjectQueue } from '@nestjs/bull';
import { Queue } from 'bull';
import { PrismaService } from '../common/prisma/prisma.service';
import { CreateCallDto } from './dto/create-call.dto';
import { v4 as uuidv4 } from 'uuid';
import * as crypto from 'crypto';

@Injectable()
export class CallsService {
  private readonly logger = new Logger(CallsService.name);

  constructor(
    private readonly prisma: PrismaService,
    @InjectQueue('calls') private readonly callsQueue: Queue,
  ) {}

  async createCall(callerId: string, dto: CreateCallDto) {
    // Validate receiver exists and is active
    const receiver = await this.prisma.user.findUnique({
      where: { id: dto.receiverId },
    });

    if (!receiver || receiver.accountStatus !== 'ACTIVE') {
      throw new NotFoundException('Receiver not found or inactive');
    }

    // Check if blocked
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

    // Create call record
    const call = await this.prisma.call.create({
      data: {
        callerId,
        receiverId: dto.receiverId,
        callType: dto.callType,
        status: 'INITIATED',
        startedAt: new Date(),
      },
    });

    // Create session token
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

    // Update call status
    await this.prisma.call.update({
      where: { id: call.id },
      data: { status: 'RINGING' },
    });

    this.logger.log(`Call initiated: ${call.id} from ${callerId} to ${dto.receiverId}`);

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
        answeredAt: new Date(),
      },
    });

    this.logger.log(`Call accepted: ${callId}`);

    return {
      callId: updatedCall.id,
      status: updatedCall.status,
      answeredAt: updatedCall.answeredAt,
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

    await this.prisma.call.update({
      where: { id: callId },
      data: {
        status: 'ENDED',
        endedAt: new Date(),
        endReason: 'USER_ENDED',
      },
    });

    // Cleanup sessions
    await this.prisma.callSession.updateMany({
      where: { callId },
      data: { connectionState: 'closed' },
    });

    this.logger.log(`Call ended: ${callId}`);
  }

  async getCallHistory(userId: string, page: number = 1, limit: number = 20) {
    const skip = (page - 1) * limit;

    const calls = await this.prisma.call.findMany({
      where: {
        OR: [
          { callerId: userId },
          { receiverId: userId },
        ],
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
        OR: [
          { callerId: userId },
          { receiverId: userId },
        ],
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
}
