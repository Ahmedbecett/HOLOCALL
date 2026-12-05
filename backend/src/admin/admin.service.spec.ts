import { ExecutionContext, ForbiddenException, NotFoundException } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { AdminService } from './admin.service';
import { AdminGuard } from './admin.guard';
import { PrismaService } from '../common/prisma/prisma.service';
import { IceService } from '../ice/ice.service';
import { GeminiService } from '../ai/gemini.service';

describe('AdminService & AdminGuard', () => {
  it('returns live counts alongside DB, TURN, and Gemini health metrics', async () => {
    const prisma = {
      $queryRaw: jest.fn().mockResolvedValue([{ '?column?': 1 }]),
      user: {
        count: jest
          .fn()
          .mockResolvedValueOnce(120)
          .mockResolvedValueOnce(115)
          .mockResolvedValueOnce(5),
      },
      call: { count: jest.fn().mockResolvedValueOnce(450).mockResolvedValueOnce(7) },
      message: { count: jest.fn().mockResolvedValue(9800) },
      report: { count: jest.fn().mockResolvedValue(3) },
      subscription: { count: jest.fn().mockResolvedValue(14) },
      avatarJob: { count: jest.fn().mockResolvedValueOnce(2).mockResolvedValueOnce(1) },
    } as unknown as PrismaService;

    const ice = {
      getUsageStats: jest.fn().mockReturnValue({
        turnConfigured: true,
        provider: 'metered',
        grantsLastHour: 18,
        totalGrants: 42,
        quotaBlocks: 0,
        maxCredentialsPerUserPerHour: 60,
      }),
    } as unknown as IceService;

    const gemini = {
      isConfigured: true,
      modelName: 'gemini-flash-latest',
      lastFailureReason: null,
    } as unknown as GeminiService;

    const service = new AdminService(prisma, ice, gemini);
    const stats = await service.getDashboardStats();

    expect(stats.totalUsers).toBe(120);
    expect(stats.activeCalls).toBe(7);
    expect(stats.totalMessages).toBe(9800);
    expect(stats.pendingReports).toBe(3);
    expect(stats.activeSubscriptions).toBe(14);
    expect(stats.systemHealth.database.ok).toBe(true);
    expect(stats.systemHealth.turn.provider).toBe('metered');
    expect(stats.systemHealth.gemini.configured).toBe(true);
  });

  it('persists report resolution status and writes an admin audit log entry', async () => {
    const reportUpdate = jest.fn().mockResolvedValue({ id: 'rep-1', status: 'DISMISSED' });
    const auditCreate = jest.fn().mockResolvedValue({ id: 'log-1' });
    const prisma = {
      report: {
        findUnique: jest.fn().mockResolvedValue({ id: 'rep-1', reportedUserId: 'u-bad' }),
        update: reportUpdate,
      },
      adminAuditLog: { create: auditCreate },
    } as unknown as PrismaService;

    const service = new AdminService(prisma, {} as IceService, {} as GeminiService);
    const out = await service.reviewReport('rep-1', 'admin-1', 'DISMISS');

    expect(out.success).toBe(true);
    expect(reportUpdate).toHaveBeenCalledWith(
      expect.objectContaining({
        where: { id: 'rep-1' },
        data: expect.objectContaining({ status: 'DISMISSED', reviewedBy: 'admin-1' }),
      }),
    );
    expect(auditCreate).toHaveBeenCalledWith(
      expect.objectContaining({
        data: expect.objectContaining({ action: 'REVIEW_REPORT_DISMISSED', targetId: 'u-bad' }),
      }),
    );
  });

  it('throws NotFoundException when reviewing a non-existent report', async () => {
    const prisma = {
      report: { findUnique: jest.fn().mockResolvedValue(null) },
    } as unknown as PrismaService;
    const service = new AdminService(prisma, {} as IceService, {} as GeminiService);
    await expect(service.reviewReport('missing', 'admin-1', 'RESOLVE')).rejects.toBeInstanceOf(
      NotFoundException,
    );
  });

  it('AdminGuard enforces ADMIN_USER_IDS and x-admin-api-key', () => {
    const env: Record<string, string> = {
      ADMIN_USER_IDS: 'admin-1,admin-2',
      ADMIN_API_KEY: 'secret-key-99',
    };
    const config = {
      get: (k: string) => env[k],
    } as unknown as ConfigService;
    const guard = new AdminGuard(config);

    const makeCtx = (req: any) =>
      ({ switchToHttp: () => ({ getRequest: () => req }) }) as unknown as ExecutionContext;

    expect(guard.canActivate(makeCtx({ headers: {}, user: { id: 'admin-1' } }))).toBe(true);
    expect(
      guard.canActivate(makeCtx({ headers: { 'x-admin-api-key': 'secret-key-99' }, user: null })),
    ).toBe(true);
    expect(() =>
      guard.canActivate(makeCtx({ headers: {}, user: { id: 'ordinary-user' } })),
    ).toThrow(ForbiddenException);
  });
});
