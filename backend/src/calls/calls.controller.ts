import { Controller, Get, Post, Body, Param, Query } from '@nestjs/common';
import { ApiTags, ApiOperation, ApiBearerAuth, ApiQuery } from '@nestjs/swagger';
import { CallsService } from './calls.service';
import { CreateCallDto } from './dto/create-call.dto';
import { CurrentUser } from '../common/decorators/current-user.decorator';
import { ParseUUIDPipe } from '../common/pipes/parse-uuid.pipe';

@ApiTags('calls')
@Controller('calls')
@ApiBearerAuth()
export class CallsController {
  constructor(private readonly callsService: CallsService) {}

  @Post()
  @ApiOperation({ summary: 'Initiate a call' })
  async createCall(@CurrentUser('id') userId: string, @Body() dto: CreateCallDto) {
    return this.callsService.createCall(userId, dto);
  }

  @Post(':id/accept')
  @ApiOperation({ summary: 'Accept an incoming call' })
  async acceptCall(
    @CurrentUser('id') userId: string,
    @Param('id', new ParseUUIDPipe()) id: string,
  ) {
    return this.callsService.acceptCall(userId, id);
  }

  @Post(':id/reject')
  @ApiOperation({ summary: 'Reject an incoming call' })
  async rejectCall(
    @CurrentUser('id') userId: string,
    @Param('id', new ParseUUIDPipe()) id: string,
  ) {
    return this.callsService.rejectCall(userId, id);
  }

  @Post(':id/end')
  @ApiOperation({ summary: 'End an active call' })
  async endCall(@CurrentUser('id') userId: string, @Param('id', new ParseUUIDPipe()) id: string) {
    return this.callsService.endCall(userId, id);
  }

  @Get('history')
  @ApiOperation({ summary: 'Get call history' })
  @ApiQuery({ name: 'page', required: false })
  @ApiQuery({ name: 'limit', required: false })
  async getCallHistory(
    @CurrentUser('id') userId: string,
    @Query('page') page?: number,
    @Query('limit') limit?: number,
  ) {
    return this.callsService.getCallHistory(userId, page || 1, limit || 20);
  }

  /**
   * The ring the receiver's phone polls for. Push (FCM) is the primary path,
   * but it needs a Firebase service account in the server env; when that is
   * absent the call would ring nowhere. This endpoint makes an in-app ring
   * possible regardless of push configuration.
   *
   * MUST stay declared before `@Get(':id')`, otherwise "incoming" is parsed as
   * a call id.
   */
  @Get('incoming')
  @ApiOperation({ summary: 'Ringing call addressed to the caller, if any' })
  async incoming(@CurrentUser('id') userId: string) {
    return this.callsService.getIncomingCall(userId);
  }

  @Get(':id')
  @ApiOperation({ summary: 'Get call details' })
  async getCallById(
    @CurrentUser('id') userId: string,
    @Param('id', new ParseUUIDPipe()) id: string,
  ) {
    return this.callsService.getCallById(id, userId);
  }
}
