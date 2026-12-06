import { Injectable, Logger } from '@nestjs/common';
import { PrismaService } from '../common/prisma/prisma.service';
import { Notification, NotificationType } from '@prisma/client';
import { FcmService } from './fcm.service';

@Injectable()
export class NotificationsService {
  private readonly logger = new Logger(NotificationsService.name);

  constructor(
    private readonly prisma: PrismaService,
    private readonly fcm: FcmService,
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

    this.deliverPersistedNotification(userId, notification);
    return notification;
  }

  /** Dispatch a notification that has already been committed to the database. */
  deliverPersistedNotification(userId: string, notification: Notification): void {
    // Fire-and-forget push delivery — a failed push never breaks the caller.
    this.deliverPush(userId, notification).catch((error) =>
      this.logger.warn(`Push delivery for ${notification.id} failed: ${error?.message || error}`),
    );
  }

  /**
   * Send an FCM push to every registered device of the user (ADC auth —
   * no JSON key). Incoming-call pushes carry the call metadata as `data`
   * so the Android app can open the full-screen call screen.
   */
  private async deliverPush(userId: string, notification: Notification): Promise<void> {
    if (!this.fcm.isEnabled) {
      return;
    }

    const devices = await this.prisma.device.findMany({
      where: { userId, pushToken: { not: null } },
      select: { pushToken: true },
    });

    const tokens = devices.map((d) => d.pushToken).filter((t): t is string => Boolean(t));

    if (tokens.length === 0) {
      return;
    }

    const invalidTokens = await this.fcm.sendToTokens(tokens, {
      // Calls and messages are data-only so Android's service can build the
      // correct full-screen/deep-link PendingIntent. Other types may use the
      // platform-rendered notification payload.
      ...(['INCOMING_CALL', 'MESSAGE'].includes(notification.notificationType)
        ? {}
        : { title: notification.title ?? undefined, body: notification.body ?? undefined }),
      data: {
        type: notification.notificationType,
        notificationId: notification.id,
        ...stringifyPayload(notification.payload as Record<string, any>),
      },
    });

    if (invalidTokens.length > 0) {
      await this.prisma.device.updateMany({
        where: { userId, pushToken: { in: invalidTokens } },
        data: { pushToken: null },
      });
      this.logger.warn(`Removed ${invalidTokens.length} expired push token(s) for user ${userId}`);
    }
  }

  async createIncomingCallNotification(
    userId: string,
    callerId: string,
    callId: string,
    callerName: string,
    callType: string = 'HOLOGRAM',
  ) {
    return this.createNotification(
      userId,
      'INCOMING_CALL',
      `Incoming call from ${callerName}`,
      `${callerName} is calling you`,
      { callId, callerId, callerName, callType },
    );
  }

  async createMissedCallNotification(userId: string, callerId: string, callerName: string) {
    return this.createNotification(
      userId,
      'MISSED_CALL',
      `Missed call from ${callerName}`,
      `${callerName} tried to call you`,
      { callerId, callerName },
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

  async createAvatarFailedNotification(userId: string) {
    return this.createNotification(
      userId,
      'AVATAR_FAILED',
      'Avatar creation failed',
      'We could not create your digital avatar. You can try again.',
      {},
    );
  }
}

function stringifyPayload(payload: Record<string, any> | null | undefined): Record<string, string> {
  const out: Record<string, string> = {};
  if (!payload) return out;
  for (const [k, v] of Object.entries(payload)) {
    if (v === null || v === undefined) continue;
    out[k] = typeof v === 'string' ? v : JSON.stringify(v);
  }
  return out;
}
