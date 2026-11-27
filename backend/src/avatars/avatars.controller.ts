import { Controller, Get, Post, Patch, Delete, Body, Param } from '@nestjs/common';
import { ApiTags, ApiOperation, ApiBearerAuth } from '@nestjs/swagger';
import { AvatarsService } from './avatars.service';
import { CreateAvatarJobDto } from './dto/create-avatar-job.dto';
import { CurrentUser } from '../common/decorators/current-user.decorator';
import { ParseUUIDPipe } from '../common/pipes/parse-uuid.pipe';

@ApiTags('avatars')
@Controller('avatars')
@ApiBearerAuth()
export class AvatarsController {
  constructor(private readonly avatarsService: AvatarsService) {}

  @Get('me')
  @ApiOperation({ summary: 'Get my avatar' })
  async getMyAvatar(@CurrentUser('id') userId: string) {
    return this.avatarsService.getMyAvatar(userId);
  }

  @Post('jobs')
  @ApiOperation({ summary: 'Create avatar reconstruction job' })
  async createJob(
    @CurrentUser('id') userId: string,
    @Body() dto: CreateAvatarJobDto,
  ) {
    return this.avatarsService.createJob(userId, dto);
  }

  @Get('jobs/:id')
  @ApiOperation({ summary: 'Get job status' })
  async getJobStatus(@Param('id', new ParseUUIDPipe()) id: string) {
    return this.avatarsService.getJobStatus(id);
  }

  @Get('jobs')
  @ApiOperation({ summary: 'Get my avatar jobs' })
  async getUserJobs(@CurrentUser('id') userId: string) {
    return this.avatarsService.getUserJobs(userId);
  }

  @Get(':id/model-url')
  @ApiOperation({ summary: 'Get signed URL for avatar model' })
  async getModelUrl(@Param('id', new ParseUUIDPipe()) id: string) {
    return this.avatarsService.getSignedModelUrl(id);
  }

  @Get(':id/preview-url')
  @ApiOperation({ summary: 'Get signed URL for avatar preview' })
  async getPreviewUrl(@Param('id', new ParseUUIDPipe()) id: string) {
    return this.avatarsService.getSignedPreviewUrl(id);
  }

  @Patch('me/quality')
  @ApiOperation({ summary: 'Update avatar quality level' })
  async updateQuality(
    @CurrentUser('id') userId: string,
    @Body('qualityLevel') qualityLevel: 'LOW' | 'MEDIUM' | 'HIGH',
  ) {
    return this.avatarsService.updateQualityLevel(userId, qualityLevel);
  }

  @Delete('me')
  @ApiOperation({ summary: 'Delete my avatar' })
  async deleteAvatar(@CurrentUser('id') userId: string) {
    return this.avatarsService.deleteAvatar(userId);
  }
}
