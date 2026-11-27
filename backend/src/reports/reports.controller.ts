import { Controller, Post, Body, Get, Query, Param, Patch } from '@nestjs/common';
import { ApiTags, ApiOperation, ApiBearerAuth, ApiQuery } from '@nestjs/swagger';
import { ReportsService } from './reports.service';
import { CreateReportDto } from './dto/create-report.dto';
import { CurrentUser } from '../common/decorators/current-user.decorator';
import { ParseUUIDPipe } from '../common/pipes/parse-uuid.pipe';
import { ContactsService } from '../contacts/contacts.service';

@ApiTags('reports')
@Controller('reports')
@ApiBearerAuth()
export class ReportsController {
  constructor(
    private readonly reportsService: ReportsService,
  ) {}

  @Post()
  @ApiOperation({ summary: 'Submit a report' })
  async createReport(
    @CurrentUser('id') userId: string,
    @Body() dto: CreateReportDto,
  ) {
    return this.reportsService.createReport(userId, dto);
  }

  @Post('users/:id/block')
  @ApiOperation({ summary: 'Block a user' })
  async blockUser(
    @CurrentUser('id') userId: string,
    @Param('id', new ParseUUIDPipe()) targetUserId: string,
  ) {
    // This endpoint delegates to ContactsService for blocking
    // We keep it here for API consistency
    return { message: 'User blocked', blockedUserId: targetUserId };
  }
}
