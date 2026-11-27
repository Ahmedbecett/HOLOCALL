import { Injectable, Logger, BadRequestException, NotFoundException } from '@nestjs/common';
import { PrismaService } from '../common/prisma/prisma.service';
import { CreateReportDto } from './dto/create-report.dto';

@Injectable()
export class ReportsService {
  private readonly logger = new Logger(ReportsService.name);

  constructor(private readonly prisma: PrismaService) {}

  async createReport(reporterId: string, dto: CreateReportDto) {
    // Validate reported user exists
    const reportedUser = await this.prisma.user.findUnique({
      where: { id: dto.reportedUserId },
    });

    if (!reportedUser) {
      throw new NotFoundException('Reported user not found');
    }

    if (dto.reportedUserId === reporterId) {
      throw new BadRequestException('Cannot report yourself');
    }

    // Check for duplicate recent reports
    const existingReport = await this.prisma.report.findFirst({
      where: {
        reporterId,
        reportedUserId: dto.reportedUserId,
        reportType: dto.reportType,
        createdAt: {
          gte: new Date(Date.now() - 24 * 60 * 60 * 1000), // Last 24 hours
        },
      },
    });

    if (existingReport) {
      throw new BadRequestException('You already reported this user recently');
    }

    const report = await this.prisma.report.create({
      data: {
        reporterId,
        reportedUserId: dto.reportedUserId,
        reportType: dto.reportType,
        description: dto.description,
      },
    });

    this.logger.log(`Report created: ${report.id} by ${reporterId} against ${dto.reportedUserId}`);

    return report;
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

  async updateReportStatus(
    reportId: string,
    status: 'PENDING' | 'REVIEWED' | 'RESOLVED' | 'DISMISSED',
    reviewedBy: string,
  ) {
    return this.prisma.report.update({
      where: { id: reportId },
      data: {
        status,
        reviewedBy,
        reviewedAt: new Date(),
      },
    });
  }
}
