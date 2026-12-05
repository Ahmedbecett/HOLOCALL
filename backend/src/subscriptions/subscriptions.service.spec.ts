import { BadRequestException, UnauthorizedException } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { SubscriptionPlan, SubscriptionStatus } from '@prisma/client';
import { createHmac } from 'crypto';
import { PrismaService } from '../common/prisma/prisma.service';
import { BillingWebhookEvent, SubscriptionsService } from './subscriptions.service';

function makeService(
  prismaOverrides: Partial<Record<string, jest.Mock>>,
  env: Record<string, string> = {},
) {
  const prisma = {
    subscription: {
      findFirst: jest.fn().mockResolvedValue(null),
      create: jest.fn(),
      update: jest.fn(),
      ...prismaOverrides,
    },
  } as unknown as PrismaService;
  const config = {
    get: (k: string) => env[k],
  } as unknown as ConfigService;
  return { service: new SubscriptionsService(prisma, config), prisma };
}

describe('SubscriptionsService', () => {
  it('lists FREE, PLUS, and CREATOR plans with structured entitlements', () => {
    const { service } = makeService({});
    const plans = service.listPlans();
    expect(plans.map((p) => p.id)).toEqual(['FREE', 'PLUS', 'CREATOR']);
    expect(plans[0].priceMonthlyUsd).toBe(0);
    expect(plans[1].entitlements.hdHologramCalls).toBe(true);
    expect(plans[2].entitlements.monthly3dReconstructions).toBeGreaterThan(
      plans[1].entitlements.monthly3dReconstructions,
    );
  });

  it('returns FREE entitlements when user has no subscription record', async () => {
    const { service } = makeService({});
    const res = await service.getMySubscription('u1');
    expect(res.effectivePlan).toBe(SubscriptionPlan.FREE);
    expect(res.entitlements.hdHologramCalls).toBe(false);
    expect(res.subscription).toBeNull();
  });

  it('degrades expired paid subscriptions cleanly to FREE', async () => {
    const past = new Date(Date.now() - 60_000);
    const { service } = makeService({
      findFirst: jest.fn().mockResolvedValue({
        id: 'sub-1',
        userId: 'u1',
        planId: SubscriptionPlan.PLUS,
        status: SubscriptionStatus.ACTIVE,
        startsAt: new Date(Date.now() - 31 * 86400_000),
        expiresAt: past,
      }),
    });

    const res = await service.getMySubscription('u1');
    expect(res.effectivePlan).toBe(SubscriptionPlan.FREE);
    expect(res.status).toBe(SubscriptionStatus.EXPIRED);
  });

  it('creates checkout session only for paid tiers (rejects FREE)', async () => {
    const { service } = makeService({});
    await expect(service.createCheckoutSession('u1', SubscriptionPlan.FREE)).rejects.toBeInstanceOf(
      BadRequestException,
    );

    const session = await service.createCheckoutSession('u1', SubscriptionPlan.CREATOR);
    expect(session.planId).toBe(SubscriptionPlan.CREATOR);
    expect(session.checkoutUrl).toContain('plan=CREATOR');
  });

  it('cancels an active paid subscription while preserving expiresAt', async () => {
    const future = new Date(Date.now() + 10 * 86400_000);
    const updateMock = jest.fn().mockResolvedValue({
      id: 'sub-2',
      planId: SubscriptionPlan.PLUS,
      status: SubscriptionStatus.CANCELLED,
      startsAt: new Date(),
      expiresAt: future,
    });
    const { service } = makeService({
      findFirst: jest.fn().mockResolvedValue({
        id: 'sub-2',
        userId: 'u1',
        planId: SubscriptionPlan.PLUS,
        status: SubscriptionStatus.ACTIVE,
        startsAt: new Date(),
        expiresAt: future,
      }),
      update: updateMock,
    });

    const out = await service.cancelSubscription('u1');
    expect(out.cancelled).toBe(true);
    expect(out.subscription.status).toBe(SubscriptionStatus.CANCELLED);
    expect(updateMock).toHaveBeenCalledWith({
      where: { id: 'sub-2' },
      data: { status: SubscriptionStatus.CANCELLED },
    });
  });

  it('verifies HMAC-SHA256 webhook signature and rejects forged webhooks', async () => {
    const secret = 'whsec_test_12345';
    const createMock = jest.fn().mockResolvedValue({
      id: 'sub-new',
      userId: 'u-paid',
      planId: SubscriptionPlan.PLUS,
      status: SubscriptionStatus.ACTIVE,
    });
    const { service } = makeService({ create: createMock }, { STRIPE_WEBHOOK_SECRET: secret });

    const event: BillingWebhookEvent = {
      type: 'subscription.activated',
      userId: 'u-paid',
      planId: SubscriptionPlan.PLUS,
    };
    const raw = JSON.stringify(event);

    await expect(service.handleWebhook(raw, 'sha256=deadbeef', event)).rejects.toBeInstanceOf(
      UnauthorizedException,
    );

    const validSig = 'sha256=' + createHmac('sha256', secret).update(raw).digest('hex');
    const res = await service.handleWebhook(raw, validSig, event);
    expect(res).toEqual({
      received: true,
      subscriptionId: 'sub-new',
      status: SubscriptionStatus.ACTIVE,
      planId: SubscriptionPlan.PLUS,
    });
  });
});
