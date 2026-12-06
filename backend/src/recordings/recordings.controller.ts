import { Controller, Post, Get, Patch, Param, Body, UseGuards } from '@nestjs/common';
import { ApiTags, ApiOperation, ApiBearerAuth } from '@nestjs/swagger';
import { RecordingsService } from './recordings.service';
import { CreateRecordingDto, UpdateRecordingDto } from './dto/create-recording.dto';
import { JwtAuthGuard } from '../auth/guards/jwt-auth.guard';
import { CurrentUser } from '../common/decorators/current-user.decorator';

@ApiTags('recordings')
@Controller('recordings')
@UseGuards(JwtAuthGuard)
@ApiBearerAuth()
export class RecordingsController {
  constructor(private readonly recordings: RecordingsService) {}

  @Post()
  @ApiOperation({ summary: 'بدء تسجيل مكالمة كهولوغرام' })
  async start(@CurrentUser('id') userId: string, @Body() dto: CreateRecordingDto) {
    return this.recordings.startRecording(userId, dto);
  }

  @Patch(':id/stop')
  @ApiOperation({ summary: 'إيقاف التسجيل وحفظه' })
  async stop(@CurrentUser('id') userId: string, @Param('id') id: string) {
    return this.recordings.stopRecording(userId, id);
  }

  @Get()
  @ApiOperation({ summary: 'قائمة تسجيلاتي' })
  async list(@CurrentUser('id') userId: string) {
    return this.recordings.list(userId);
  }

  @Get(':id/playback')
  @ApiOperation({ summary: 'رابط إعادة عرض التسجيل (presigned)' })
  async playback(@CurrentUser('id') userId: string, @Param('id') id: string) {
    return this.recordings.getPlaybackUrl(userId, id);
  }
}
