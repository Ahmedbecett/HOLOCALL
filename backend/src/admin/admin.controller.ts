import { Controller, Get, Query, Post, Param, Body } from '@nestjs/common';
import { ApiTags, ApiOperation, ApiBearerAuth, ApiQuery } from '@nestjs/swagger';
import { AdminService } from './admin.service';
import { CurrentUser } from '../common/decorators/current-user.decorator';
import { ParseUUIDPipe } from '../common/pipes/parse-uuid.pipe';

@ApiTags('admin')
@Controller('admin')
@ApiBearerAuth()
public class AdminController {
  constructor(private readonly adminService: AdminService) {}

  @Get('dashboard')
  @ApiOperation({ summary: 'Get admin dashboard stats' })
  async getDashboardStats() {
    return this.adminService.getDashboardStats();
  }

  @Get('users')
  @ApiOperation({ summary: 'Get users list (admin)' })
  @ApiQuery({ name: 'page', required: false })
  @ApiQuery({ name: 'limit', required: false })
  @ApiQuery({ name: 'search', required: false })
  async getUsers(
    @Query('page') page?: number,
    @Query('limit') limit?: number,
    @Query('search') search?: string,
  ) {
    return this.adminService.getUsers(page || 1, limit || 20, search);
  }

  @Get('avatar-jobs')
  @ApiOperation({ summary: 'Get avatar processing jobs (admin)' })
  @ApiQuery({ name: 'page', required: false })
  @ApiQuery({ name: 'limit', required: false })
  @ApiQuery({ name: 'status', required: false })
  async getAvatarJobs(
    @Query('page') page?: number,
    @Query('limit') limit?: number,
    @Query('status') status?: string,
  ) {
    return this.adminService.getAvatarJobs(page || 1, limit || 20, status);
  }

  @Get('reports')
  @ApiOperation({ summary: 'Get reports (admin)' })
  @ApiQuery({ name: 'page', required: false })
  @ApiQuery({ name: 'limit', required: false })
  @ApiQuery({ name: 'status', required: false })
  async getReports(
    @Query('page') page?: number,
    @Query('limit') limit?: number,
    @Query('status') status?: string,
  ) {
    return this.adminService.getReports(page || 1, limit || 20, status);
  }

  @Post('reports/:id/review')
  @ApiOperation({ summary: 'Review a report' })
  async reviewReport(
    @Param('id', new ParseUUIDPipe()) id: string,
    @CurrentUser('id') adminId: string,
    @Body() body: { status: 'REVIEWED' | 'RESOLVED' | 'DISMISSED' },
  ) {
    return this.adminService.logAuditAction(
      adminId,
      'REVIEW_REPORT',
      'report',
      id,
      { newStatus: body.status },
    );
  }
}
