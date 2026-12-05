import {
  Controller,
  Get,
  Post,
  Patch,
  Delete,
  Body,
  Param,
  Query,
  Res,
  StreamableFile,
} from '@nestjs/common';
import { ApiTags, ApiOperation, ApiBearerAuth } from '@nestjs/swagger';
import { Response } from 'express';
import { AvatarsService } from './avatars.service';
import { CreateAvatarJobDto } from './dto/create-avatar-job.dto';
import { UpdateAvatarCustomizationDto } from './dto/update-avatar-customization.dto';
import { CustomizationFromDescriptionDto } from './dto/customization-from-description.dto';
import { CurrentUser } from '../common/decorators/current-user.decorator';
import { Public } from '../common/decorators/public.decorator';
import { ParseUUIDPipe } from '../common/pipes/parse-uuid.pipe';

@ApiTags('avatars')
@Controller('avatars')
@ApiBearerAuth()
export class AvatarsController {
  constructor(private readonly avatarsService: AvatarsService) {}

  @Get('me')
  @ApiOperation({ summary: 'Get my avatar (incl. customization + AI-provenance label)' })
  async getMyAvatar(@CurrentUser('id') userId: string) {
    return this.avatarsService.getMyAvatar(userId);
  }

  @Post('jobs')
  @ApiOperation({
    summary: 'Create avatar reconstruction job',
    description:
      'Requires explicit consent: photos must belong to the user and the depicted person must approve.',
  })
  async createJob(@CurrentUser('id') userId: string, @Body() dto: CreateAvatarJobDto) {
    return this.avatarsService.createJob(userId, dto);
  }

  @Get('jobs/:id')
  @ApiOperation({ summary: 'Get job status (owner only)' })
  async getJobStatus(
    @CurrentUser('id') userId: string,
    @Param('id', new ParseUUIDPipe()) id: string,
  ) {
    return this.avatarsService.getJobStatus(id, userId);
  }

  @Get('jobs')
  @ApiOperation({ summary: 'Get my avatar jobs' })
  async getUserJobs(@CurrentUser('id') userId: string) {
    return this.avatarsService.getUserJobs(userId);
  }

  @Public()
  @Get('asset/:mediaId')
  @ApiOperation({
    summary: 'Download HMAC-signed DB-cached avatar GLB/preview (zero S3 required)',
  })
  async streamSignedAsset(
    @Param('mediaId', new ParseUUIDPipe()) mediaId: string,
    @Query('exp') exp: string,
    @Query('sig') sig: string,
    @Res({ passthrough: true }) res: Response,
  ): Promise<StreamableFile> {
    const row = await this.avatarsService.fetchSignedAvatarAsset(mediaId, exp, sig);
    res.set({
      'Content-Type': row.mime,
      'Content-Length': String(row.size),
      'Cache-Control': 'private, max-age=3600',
      'X-Content-Type-Options': 'nosniff',
    });
    return new StreamableFile(Buffer.from(row.data), { type: row.mime });
  }

  @Get(':id/model-url')
  @ApiOperation({ summary: 'Get signed URL for avatar model (owner only)' })
  async getModelUrl(
    @CurrentUser('id') userId: string,
    @Param('id', new ParseUUIDPipe()) id: string,
  ) {
    return this.avatarsService.getSignedModelUrl(id, userId);
  }

  @Get(':id/preview-url')
  @ApiOperation({ summary: 'Get signed URL for avatar preview (owner only)' })
  async getPreviewUrl(
    @CurrentUser('id') userId: string,
    @Param('id', new ParseUUIDPipe()) id: string,
  ) {
    return this.avatarsService.getSignedPreviewUrl(id, userId);
  }

  @Patch('me/customization')
  @ApiOperation({
    summary: 'Update avatar customization (clothing / appearance / pose / background)',
  })
  async updateCustomization(
    @CurrentUser('id') userId: string,
    @Body() dto: UpdateAvatarCustomizationDto,
  ) {
    return this.avatarsService.updateCustomization(userId, dto);
  }

  @Post('me/customization/from-description')
  @ApiOperation({
    summary: 'AI: describe your look in words -> applied customization',
    description:
      'Gemini converts a free-text description (any language) into a whitelist-locked ' +
      'customization profile and applies it. 503 when the server has no GEMINI_API_KEY.',
  })
  async customizationFromDescription(
    @CurrentUser('id') userId: string,
    @Body() dto: CustomizationFromDescriptionDto,
  ) {
    return this.avatarsService.applyCustomizationFromDescription(userId, dto.description);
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
  @ApiOperation({ summary: 'Delete my avatar (removes model, previews and assets)' })
  async deleteAvatar(@CurrentUser('id') userId: string) {
    return this.avatarsService.deleteAvatar(userId);
  }
}
