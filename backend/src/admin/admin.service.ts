import { Injectable, Logger } from '@nestjs/common';
import { Prisma } from '@prisma/client';
import { PrismaService } from '../common/prisma/prisma.service';

@Injectable()
export class AdminService {
  private readonly logger = new Logger(AdminService.name);

  constructor(private readonly prisma: PrismaService) {}

  async getDashboardStats() {
    const [
      totalUsers,
      activeUsers,
      totalCalls,
      activeCalls,
      totalMessages,
      pendingReports,
      totalAvatars,
      completedAvatars,
    ] = await Promise.all([
      this.prisma.user.count(),
      this.prisma.user.count({ where: { accountStatus: 'ACTIVE' } }),
      this.prisma.call.count(),
      this.prisma.call.count({ where: { status: 'CONNECTED' } }),
      this.prisma.message.count(),
      this.prisma.report.count({ where: { status: 'PENDING' } }),
      this.prisma.avatar.count(),
      this.prisma.avatar.count({ where: { processingStatus: 'COMPLETED' } }),
    ]);

    return {
      users: { total: totalUsers, active: activeUsers },
      calls: { total: totalCalls, active: activeCalls },
      messages: { total: totalMessages },
      reports: { pending: pendingReports },
      avatars: { total: totalAvatars, completed: completedAvatars },
    };
  }

  async getUsers(page: number = 1, limit: number = 20, search?: string) {
    const skip = (page - 1) * limit;
    const where: Prisma.UserWhereInput = search
      ? {
          OR: [
            { username: { contains: search, mode: Prisma.QueryMode.insensitive } },
            { email: { contains: search, mode: Prisma.QueryMode.insensitive } },
            { displayName: { contains: search, mode: Prisma.QueryMode.insensitive } },
          ],
        }
      : {};

    const users = await this.prisma.user.findMany({
      where,
      select: {
        id: true,
        username: true,
        email: true,
        displayName: true,
        accountStatus: true,
        createdAt: true,
        profile: { select: { countryCode: true, language: true } },
        avatar: { select: { processingStatus: true } },
      },
      skip,
      take: limit,
      orderBy: { createdAt: 'desc' },
    });

    const total = await this.prisma.user.count({ where });

    return {
      items: users,
      meta: { total, page, limit, totalPages: Math.ceil(total / limit) },
    };
  }

  async getAvatarJobs(page: number = 1, limit: number = 20, status?: string) {
    const skip = (page - 1) * limit;
    const where = status ? { jobStatus: status as any } : {};

    const jobs = await this.prisma.avatarJob.findMany({
      where,
      include: {
        user: { select: { id: true, username: true } },
      },
      skip,
      take: limit,
      orderBy: { createdAt: 'desc' },
    });

    const total = await this.prisma.avatarJob.count({ where });

    return {
      items: jobs,
      meta: { total, page, limit, totalPages: Math.ceil(total / limit) },
    };
  }

  async getReports(page: number = 1, limit: number = 20, status?: string) {
    const skip = (page - 1) * limit;
    const where = status ? { status: status as any } : {};

    const reports = await this.prisma.report.findMany({
      where,
      include: {
        reporter: { select: { id: true, username: true } },
        reportedUser: { select: { id: true, username: true } },
      },
      skip,
      take: limit,
      orderBy: { createdAt: 'desc' },
    });

    const total = await this.prisma.report.count({ where });

    return {
      items: reports,
      meta: { total, page, limit, totalPages: Math.ceil(total / limit) },
    };
  }

  async logAuditAction(
    performerId: string,
    action: string,
    resource: string,
    targetId?: string,
    details?: Record<string, any>,
  ) {
    return this.prisma.adminAuditLog.create({
      data: {
        performerId,
        action,
        resource,
        targetId,
        details: details || {},
      },
    });
  }
}
