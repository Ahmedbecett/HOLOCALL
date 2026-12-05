import { Injectable, NotFoundException } from '@nestjs/common';
import { PrismaService } from '../common/prisma/prisma.service';
import { IceService } from '../ice/ice.service';
import { GeminiService } from '../ai/gemini.service';

@Injectable()
export class AdminService {
  constructor(
    private readonly prisma: PrismaService,
    private readonly iceService: IceService,
    private readonly geminiService: GeminiService,
  ) {}

  async getDashboardStats() {
    const dbStart = Date.now();
    let dbHealthy = true;
    try {
      await this.prisma.$queryRaw`SELECT 1`;
    } catch {
      dbHealthy = false;
    }
    const dbLatencyMs = Date.now() - dbStart;

    const [
      totalUsers,
      activeUsers,
      suspendedUsers,
      totalCalls,
      activeCalls,
      totalMessages,
      pendingReports,
      activeSubscriptions,
      avatarJobsPending,
      avatarJobsFailed,
    ] = await Promise.all([
      this.prisma.user.count({ where: { deletedAt: null } }),
      this.prisma.user.count({ where: { accountStatus: 'ACTIVE', deletedAt: null } }),
      this.prisma.user.count({ where: { accountStatus: 'SUSPENDED', deletedAt: null } }),
      this.prisma.call.count(),
      this.prisma.call.count({ where: { status: { in: ['RINGING', 'CONNECTED'] } } }),
      this.prisma.message.count({ where: { deletedAt: null } }),
      this.prisma.report.count({ where: { status: 'PENDING' } }),
      this.prisma.subscription.count({
        where: { status: 'ACTIVE', planId: { not: 'FREE' } },
      }),
      this.prisma.avatarJob.count({
        where: {
          jobStatus: { in: ['PENDING', 'UPLOADING', 'PROCESSING', 'RIGGING', 'OPTIMIZING'] },
        },
      }),
      this.prisma.avatarJob.count({ where: { jobStatus: 'FAILED' } }),
    ]);

    return {
      totalUsers,
      activeUsers,
      suspendedUsers,
      totalCalls,
      activeCalls,
      totalMessages,
      pendingReports,
      activeSubscriptions,
      avatarJobs: {
        pending: avatarJobsPending,
        failed: avatarJobsFailed,
      },
      systemHealth: {
        database: { ok: dbHealthy, latencyMs: dbLatencyMs },
        turn: this.iceService.getUsageStats(),
        gemini: {
          configured: this.geminiService.isConfigured,
          model: this.geminiService.modelName,
          lastFailure: this.geminiService.lastFailureReason,
        },
        uptimeSeconds: Math.floor(process.uptime()),
        timestamp: new Date().toISOString(),
      },
    };
  }

  async getUsers(page = 1, limit = 20, status?: string) {
    const safePage = Math.max(1, Number(page) || 1);
    const safeLimit = Math.min(100, Math.max(1, Number(limit) || 20));
    const where: any = { deletedAt: null };
    if (status) where.accountStatus = status;

    const [users, total] = await Promise.all([
      this.prisma.user.findMany({
        where,
        select: {
          id: true,
          username: true,
          email: true,
          displayName: true,
          accountStatus: true,
          emailVerified: true,
          createdAt: true,
          lastSeenAt: true,
        },
        skip: (safePage - 1) * safeLimit,
        take: safeLimit,
        orderBy: { createdAt: 'desc' },
      }),
      this.prisma.user.count({ where }),
    ]);

    return {
      users,
      pagination: {
        page: safePage,
        limit: safeLimit,
        total,
        pages: Math.ceil(total / safeLimit),
      },
    };
  }

  async suspendUser(userId: string, adminId: string, reason: string) {
    const user = await this.prisma.user.findUnique({ where: { id: userId }, select: { id: true } });
    if (!user) throw new NotFoundException('User not found');

    await this.prisma.user.update({
      where: { id: userId },
      data: { accountStatus: 'SUSPENDED' },
    });

    await this.prisma.adminAuditLog.create({
      data: {
        performerId: adminId || null,
        targetId: userId,
        action: 'SUSPEND_USER',
        resource: 'user',
        details: { reason },
      },
    });

    return { success: true };
  }

  async activateUser(userId: string, adminId: string) {
    const user = await this.prisma.user.findUnique({ where: { id: userId }, select: { id: true } });
    if (!user) throw new NotFoundException('User not found');

    await this.prisma.user.update({
      where: { id: userId },
      data: { accountStatus: 'ACTIVE' },
    });

    await this.prisma.adminAuditLog.create({
      data: {
        performerId: adminId || null,
        targetId: userId,
        action: 'ACTIVATE_USER',
        resource: 'user',
        details: {},
      },
    });

    return { success: true };
  }

  async getReports(status?: string, page = 1, limit = 25) {
    const safePage = Math.max(1, Number(page) || 1);
    const safeLimit = Math.min(100, Math.max(1, Number(limit) || 25));
    const where: any = status ? { status } : {};

    const [reports, total] = await Promise.all([
      this.prisma.report.findMany({
        where,
        include: {
          reporter: { select: { id: true, username: true, displayName: true } },
          reportedUser: {
            select: { id: true, username: true, displayName: true, accountStatus: true },
          },
        },
        orderBy: { createdAt: 'desc' },
        skip: (safePage - 1) * safeLimit,
        take: safeLimit,
      }),
      this.prisma.report.count({ where }),
    ]);

    return {
      reports,
      pagination: {
        page: safePage,
        limit: safeLimit,
        total,
        pages: Math.ceil(total / safeLimit),
      },
    };
  }

  async reviewReport(reportId: string, adminId: string, action: string) {
    const existing = await this.prisma.report.findUnique({
      where: { id: reportId },
      select: { id: true, reportedUserId: true },
    });
    if (!existing) throw new NotFoundException('Report not found');

    const normalized = (action || 'RESOLVE').toUpperCase();
    const nextStatus =
      normalized === 'DISMISS' || normalized === 'DISMISSED'
        ? 'DISMISSED'
        : normalized === 'REVIEW' || normalized === 'REVIEWED'
          ? 'REVIEWED'
          : 'RESOLVED';

    const updated = await this.prisma.report.update({
      where: { id: reportId },
      data: {
        status: nextStatus,
        reviewedBy: adminId || 'admin',
        reviewedAt: new Date(),
      },
    });

    await this.prisma.adminAuditLog.create({
      data: {
        performerId: adminId || null,
        targetId: existing.reportedUserId,
        action: `REVIEW_REPORT_${nextStatus}`,
        resource: 'report',
        details: { reportId, action: normalized },
      },
    });

    return { success: true, report: updated };
  }

  async getAuditLogs(limit = 50) {
    const safeLimit = Math.min(200, Math.max(1, Number(limit) || 50));
    return this.prisma.adminAuditLog.findMany({
      include: {
        performer: { select: { id: true, username: true } },
        target: { select: { id: true, username: true } },
      },
      orderBy: { createdAt: 'desc' },
      take: safeLimit,
    });
  }
}
