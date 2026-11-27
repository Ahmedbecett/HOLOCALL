import { Injectable, Logger } from '@nestjs/common';
import { PrismaService } from '../common/prisma/prisma.service';
import { NotificationType } from '@prisma/client';

@Injectable()
export class NotificationsService {
  private readonly logger = new Logger(NotificationsService.name);

  constructor(private readonly prisma: PrismaService) {}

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

    // TODO: Send push notification via FCM
    // await this.fcmService.sendToDevice(userId, { title, body, data: payload });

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
}
