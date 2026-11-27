import { ConflictException, Injectable, Logger, Optional } from '@nestjs/common';
import { DevicePlatform, NotificationType } from '@prisma/client';
import { PrismaService } from '../common/prisma/prisma.service';
import { FirebaseAdminService } from '../firebase/firebase-admin.service';
import { RegisterDeviceDto } from './dto/register-device.dto';

@Injectable()
export class NotificationsService {
  private readonly logger = new Logger(NotificationsService.name);

  constructor(
    private readonly prisma: PrismaService,
    @Optional() private readonly firebaseAdmin?: FirebaseAdminService,
  ) {}

  async getNotifications(userId: string, page: number = 1, limit: number = 20) {
    const skip = (page - 1) * limit;

    const notifications = await this.prisma.notification.findMany({
      where: { userId },
      skip,
      take: limit,
      orderBy: { createdAt: 'desc' },
    });

    const total = await this.prisma.notification.count({
      where: { userId },
    });

    const unreadCount = await this.prisma.notification.count({
      where: { userId, readAt: null },
    });

    return {
      items: notifications,
      meta: {
        total,
        page,
        limit,
        totalPages: Math.ceil(total / limit),
        hasNextPage: skip + limit < total,
        hasPreviousPage: page > 1,
      },
      unreadCount,
    };
  }

  async markAsRead(userId: string, notificationId: string) {
    return this.prisma.notification.updateMany({
      where: { id: notificationId, userId },
      data: { readAt: new Date() },
    });
  }

  async markAllAsRead(userId: string) {
    return this.prisma.notification.updateMany({
      where: { userId, readAt: null },
      data: { readAt: new Date() },
    });
  }

  async registerDevice(userId: string, dto: RegisterDeviceDto) {
    const existing = await this.prisma.device.findUnique({ where: { deviceId: dto.deviceId } });
    if (existing && existing.userId !== userId) {
      throw new ConflictException('Device is already registered to another account');
    }

    return this.prisma.device.upsert({
      where: { deviceId: dto.deviceId },
      create: {
        userId,
        deviceId: dto.deviceId,
        platform: dto.platform,
        pushToken: dto.pushToken,
        deviceName: dto.deviceName,
        lastSeenAt: new Date(),
      },
      update: {
        platform: dto.platform,
        pushToken: dto.pushToken,
        deviceName: dto.deviceName,
        lastSeenAt: new Date(),
      },
      select: { id: true, deviceId: true, platform: true, lastSeenAt: true },
    });
  }

  async createNotification(
    userId: string,
    type: NotificationType,
    title: string,
    body: string,
    payload?: Record<string, any>,
  ) {
    const notification = await this.prisma.notification.create({
      data: {
        userId,
        notificationType: type,
        title,
        body,
        payload: payload || {},
      },
    });

    await this.sendPushNotification(userId, title, body, payload);
    return notification;
  }

  async createIncomingCallNotification(userId: string, callerId: string, callId: string, callerName: string) {
    return this.createNotification(
      userId,
      'INCOMING_CALL',
      `Incoming call from ${callerName}`,
      `${callerName} is calling you`,
      { callId, callerId },
    );
  }

  async createMissedCallNotification(userId: string, callerId: string, callerName: string) {
    return this.createNotification(
      userId,
      'MISSED_CALL',
      `Missed call from ${callerName}`,
      `${callerName} tried to call you`,
      { callerId },
    );
  }

  async createFriendRequestNotification(userId: string, requesterName: string) {
    return this.createNotification(
      userId,
      'FRIEND_REQUEST',
      'New friend request',
      `${requesterName} sent you a friend request`,
      {},
    );
  }

  async createAvatarCompleteNotification(userId: string) {
    return this.createNotification(
      userId,
      'AVATAR_COMPLETE',
      'Avatar ready',
      'Your digital avatar has been created successfully!',
      {},
    );
  }

  private async sendPushNotification(
    userId: string,
    title: string,
    body: string,
    payload?: Record<string, any>,
  ): Promise<void> {
    const firebaseAdmin = this.firebaseAdmin;
    if (!firebaseAdmin) {
      this.logger.debug('Push delivery is disabled on the zero-billing MVP; notification remains stored in-app.');
      return;
    }

    const devices = await this.prisma.device.findMany({
      where: { userId, pushToken: { not: null } },
      select: { id: true, pushToken: true },
    });
    const tokens = devices.flatMap((device) => device.pushToken ? [device.pushToken] : []);
    if (tokens.length === 0) return;

    const data = Object.fromEntries(
      Object.entries(payload ?? {}).map(([key, value]) => [key, String(value)]),
    );

    try {
      const response = await firebaseAdmin.messaging.sendEachForMulticast({
        tokens,
        notification: { title, body },
        data,
      });
      const invalidTokens = response.responses.flatMap((result, index) => {
        const code = result.error?.code;
        return code === 'messaging/registration-token-not-registered'
          || code === 'messaging/invalid-registration-token'
          ? [tokens[index]]
          : [];
      });
      if (invalidTokens.length > 0) {
        await this.prisma.device.updateMany({
          where: { userId, pushToken: { in: invalidTokens } },
          data: { pushToken: null },
        });
      }
    } catch (error) {
      // Notification persistence succeeds even if FCM is temporarily unavailable.
      this.logger.error(`FCM delivery failed for user ${userId}`, error);
    }
  }
}
