import { Controller, Post, Body, Param } from '@nestjs/common';
import { ApiTags, ApiOperation, ApiBearerAuth } from '@nestjs/swagger';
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
    private readonly contactsService: ContactsService,
  ) {}

  @Post()
  @ApiOperation({ summary: 'Submit a report' })
  async createReport(@CurrentUser('id') userId: string, @Body() dto: CreateReportDto) {
    return this.reportsService.createReport(userId, dto);
  }

  @Post('users/:id/block')
  @ApiOperation({
    summary: 'Block a user (anti-impersonation / harassment measure)',
    description:
      'Creates a real block: both directions of calls/messages become forbidden and the friendship is removed.',
  })
  async blockUser(
    @CurrentUser('id') userId: string,
    @Param('id', new ParseUUIDPipe()) targetUserId: string,
  ) {
    const block = await this.contactsService.blockUser(userId, targetUserId);
    return {
      message: 'User blocked',
      blockedUserId: targetUserId,
      blockedAt: (block as any)?.createdAt ?? new Date().toISOString(),
    };
  }
}
