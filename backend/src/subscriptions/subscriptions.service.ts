import {
  BadRequestException,
  Injectable,
  Logger,
  UnauthorizedException,
} from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { SubscriptionPlan, SubscriptionStatus } from '@prisma/client';
import { createHmac, timingSafeEqual } from 'crypto';
import { PrismaService } from '../common/prisma/prisma.service';

export interface PlanDefinition {
  id: SubscriptionPlan;
  name: string;
  priceMonthlyUsd: number;
  currency: string;
  entitlements: {
    monthly3dReconstructions: number;
    hdHologramCalls: boolean;
    maxGroupMembers: number;
    aiCompanionDailyMessages: number;
    arOcclusionEnabled: boolean;
    priorityTurnRelay: boolean;
  };
}

export const SUBSCRIPTION_PLANS: Record<SubscriptionPlan, PlanDefinition> = {
  FREE: {
    id: SubscriptionPlan.FREE,
    name: 'HOLOCALL Free',
    priceMonthlyUsd: 0,
    currency: 'USD',
    entitlements: {
      monthly3dReconstructions: 1,
      hdHologramCalls: false,
      maxGroupMembers: 8,
      aiCompanionDailyMessages: 30,
      arOcclusionEnabled: true,
      priorityTurnRelay: false,
    },
  },
  PLUS: {
    id: SubscriptionPlan.PLUS,
    name: 'HOLOCALL Plus',
    priceMonthlyUsd: 9.99,
    currency: 'USD',
    entitlements: {
      monthly3dReconstructions: 5,
      hdHologramCalls: true,
      maxGroupMembers: 25,
      aiCompanionDailyMessages: 250,
      arOcclusionEnabled: true,
      priorityTurnRelay: true,
    },
  },
  CREATOR: {
    id: SubscriptionPlan.CREATOR,
    name: 'HOLOCALL Creator',
    priceMonthlyUsd: 24.99,
    currency: 'USD',
    entitlements: {
      monthly3dReconstructions: 25,
      hdHologramCalls: true,
      maxGroupMembers: 50,
      aiCompanionDailyMessages: 1000,
      arOcclusionEnabled: true,
      priorityTurnRelay: true,
    },
  },
};

export interface BillingWebhookEvent {
  type:
    | 'subscription.activated'
    | 'subscription.renewed'
    | 'subscription.past_due'
    | 'subscription.cancelled'
    | 'subscription.expired';
  userId: string;
  planId: SubscriptionPlan;
  expiresAt?: string;
}

const THIRTY_DAYS_MS = 30 * 24 * 60 * 60 * 1000;

@Injectable()
export class SubscriptionsService {
  private readonly logger = new Logger(SubscriptionsService.name);
  private readonly webhookSecret: string | undefined;
  private readonly checkoutBaseUrl: string;

  constructor(
    private readonly prisma: PrismaService,
    private readonly configService: ConfigService,
  ) {
    this.webhookSecret = this.configService.get<string>('STRIPE_WEBHOOK_SECRET')?.trim() || undefined;
    this.checkoutBaseUrl = (
      this.configService.get<string>('SUBSCRIPTION_CHECKOUT_BASE_URL') ||
      'https://billing.holocall.app/checkout'
    ).replace(/\/+$/, '');
  }

  listPlans(): PlanDefinition[] {
    return [SUBSCRIPTION_PLANS.FREE, SUBSCRIPTION_PLANS.PLUS, SUBSCRIPTION_PLANS.CREATOR];
  }

  /**
   * Returns the caller's active subscription record (if any), effective tier,
   * and resolved entitlements. Expired subscriptions degrade cleanly to FREE.
   */
  async getMySubscription(userId: string) {
    const now = new Date();
    const latest = await this.prisma.subscription.findFirst({
      where: { userId },
      orderBy: { createdAt: 'desc' },
    });

    if (!latest) {
      return {
        effectivePlan: SubscriptionPlan.FREE,
        status: SubscriptionStatus.ACTIVE,
        subscription: null,
        entitlements: SUBSCRIPTION_PLANS.FREE.entitlements,
      };
    }

    const isExpired =
      latest.expiresAt !== null && latest.expiresAt.getTime() <= now.getTime();
    const isActivePaid =
      !isExpired &&
      (latest.status === SubscriptionStatus.ACTIVE ||
        latest.status === SubscriptionStatus.CANCELLED);

    const effectivePlan = isActivePaid ? latest.planId : SubscriptionPlan.FREE;
    const effectiveStatus = isExpired ? SubscriptionStatus.EXPIRED : latest.status;

    return {
      effectivePlan,
      status: effectiveStatus,
      subscription: {
        id: latest.id,
        planId: latest.planId,
        status: effectiveStatus,
        startsAt: latest.startsAt,
        expiresAt: latest.expiresAt,
      },
      entitlements: SUBSCRIPTION_PLANS[effectivePlan].entitlements,
    };
  }

  /**
   * Creates a checkout handoff for upgrading to PLUS or CREATOR.
   * Actual entitlement activation occurs via verified billing webhook
   * (Stripe / Google Play Billing RTDN) so clients cannot self-grant paid plans.
   */
  async createCheckoutSession(userId: string, planId: SubscriptionPlan) {
    if (planId !== SubscriptionPlan.PLUS && planId !== SubscriptionPlan.CREATOR) {
      throw new BadRequestException('Checkout is only required for PLUS or CREATOR plans');
    }

    const plan = SUBSCRIPTION_PLANS[planId];
    const sessionRef = `chk_${Date.now()}_${userId.slice(0, 8)}`;
    const checkoutUrl = `${this.checkoutBaseUrl}?session=${encodeURIComponent(sessionRef)}&plan=${planId}`;

    this.logger.log(`Checkout session ${sessionRef} created for plan=${planId}`);

    return {
      sessionRef,
      planId: plan.id,
      priceMonthlyUsd: plan.priceMonthlyUsd,
      currency: plan.currency,
      checkoutUrl,
      entitlements: plan.entitlements,
    };
  }

  /**
   * Cancels the user's currently active paid subscription while preserving
   * remaining time until expiresAt.
   */
  async cancelSubscription(userId: string) {
    const active = await this.prisma.subscription.findFirst({
      where: {
        userId,
        status: SubscriptionStatus.ACTIVE,
        planId: { not: SubscriptionPlan.FREE },
      },
      orderBy: { createdAt: 'desc' },
    });

    if (!active) {
      throw new BadRequestException('No active paid subscription to cancel');
    }

    const updated = await this.prisma.subscription.update({
      where: { id: active.id },
      data: { status: SubscriptionStatus.CANCELLED },
    });

    return {
      cancelled: true,
      subscription: {
        id: updated.id,
        planId: updated.planId,
        status: updated.status,
        startsAt: updated.startsAt,
        expiresAt: updated.expiresAt,
      },
    };
  }

  /**
   * Verifies HMAC-SHA256 webhook signature (when STRIPE_WEBHOOK_SECRET is set)
   * and synchronizes the user's Subscription state in Prisma.
   */
  async handleWebhook(rawPayload: string, signatureHeader: string | undefined, event: BillingWebhookEvent) {
    if (this.webhookSecret) {
      if (!signatureHeader) {
        throw new UnauthorizedException('Missing webhook signature');
      }
      const expected = createHmac('sha256', this.webhookSecret)
        .update(rawPayload)
        .digest('hex');
      const provided = signatureHeader.replace(/^sha256=/, '').trim();
      const expectedBuf = Buffer.from(expected, 'utf8');
      const providedBuf = Buffer.from(provided, 'utf8');
      if (
        expectedBuf.length !== providedBuf.length ||
        !timingSafeEqual(expectedBuf, providedBuf)
      ) {
        throw new UnauthorizedException('Invalid webhook signature');
      }
    }

    if (!event?.userId || !event?.type) {
      throw new BadRequestException('Invalid billing webhook payload');
    }

    const planId = Object.values(SubscriptionPlan).includes(event.planId)
      ? event.planId
      : SubscriptionPlan.FREE;

    const statusByType: Record<BillingWebhookEvent['type'], SubscriptionStatus> = {
      'subscription.activated': SubscriptionStatus.ACTIVE,
      'subscription.renewed': SubscriptionStatus.ACTIVE,
      'subscription.past_due': SubscriptionStatus.PAST_DUE,
      'subscription.cancelled': SubscriptionStatus.CANCELLED,
      'subscription.expired': SubscriptionStatus.EXPIRED,
    };

    const nextStatus = statusByType[event.type];
    if (!nextStatus) {
      throw new BadRequestException(`Unsupported webhook event type: ${event.type}`);
    }

    const now = new Date();
    const expiresAt = event.expiresAt
      ? new Date(event.expiresAt)
      : new Date(now.getTime() + THIRTY_DAYS_MS);

    const existing = await this.prisma.subscription.findFirst({
      where: { userId: event.userId },
      orderBy: { createdAt: 'desc' },
    });

    const record = existing
      ? await this.prisma.subscription.update({
          where: { id: existing.id },
          data: {
            planId,
            status: nextStatus,
            expiresAt,
          },
        })
      : await this.prisma.subscription.create({
          data: {
            userId: event.userId,
            planId,
            status: nextStatus,
            startsAt: now,
            expiresAt,
          },
        });

    this.logger.log(
      `Subscription synced via webhook: event=${event.type}, plan=${record.planId}, status=${record.status}`,
    );

    return { received: true, subscriptionId: record.id, status: record.status, planId: record.planId };
  }
}
