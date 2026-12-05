import { Controller, Get, Post, Param, Query, Body, UseGuards } from '@nestjs/common';
import { ApiTags, ApiOperation, ApiBearerAuth } from '@nestjs/swagger';
import { AdminService } from './admin.service';
import { AdminGuard } from './admin.guard';
import { CurrentUser } from '../common/decorators/current-user.decorator';

@ApiTags('admin')
@ApiBearerAuth()
@UseGuards(AdminGuard)
@Controller('admin')
export class AdminController {
  constructor(private readonly adminService: AdminService) {}

  @Get('stats')
  @ApiOperation({ summary: 'Get live dashboard statistics & system health' })
  async getStats() {
    return this.adminService.getDashboardStats();
  }

  @Get('users')
  @ApiOperation({ summary: 'Get paginated users list' })
  async getUsers(
    @Query('page') page?: number,
    @Query('limit') limit?: number,
    @Query('status') status?: string,
  ) {
    return this.adminService.getUsers(page, limit, status);
  }

  @Post('users/:id/suspend')
  @ApiOperation({ summary: 'Suspend user' })
  async suspendUser(
    @Param('id') userId: string,
    @CurrentUser('id') adminId: string,
    @Body() body: { reason?: string },
  ) {
    return this.adminService.suspendUser(userId, adminId, body?.reason || 'Policy violation');
  }

  @Post('users/:id/activate')
  @ApiOperation({ summary: 'Activate user' })
  async activateUser(@Param('id') userId: string, @CurrentUser('id') adminId: string) {
    return this.adminService.activateUser(userId, adminId);
  }

  @Get('reports')
  @ApiOperation({ summary: 'Get abuse & moderation reports' })
  async getReports(
    @Query('status') status?: string,
    @Query('page') page?: number,
    @Query('limit') limit?: number,
  ) {
    return this.adminService.getReports(status, page, limit);
  }

  @Post('reports/:id/review')
  @ApiOperation({ summary: 'Resolve or dismiss a report and log audit event' })
  async reviewReport(
    @Param('id') reportId: string,
    @CurrentUser('id') adminId: string,
    @Body() body: { action: string },
  ) {
    return this.adminService.reviewReport(reportId, adminId, body?.action);
  }

  @Get('audit-logs')
  @ApiOperation({ summary: 'Get recent admin audit logs' })
  async getAuditLogs(@Query('limit') limit?: number) {
    return this.adminService.getAuditLogs(limit);
  }
}
