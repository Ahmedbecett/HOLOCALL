import { Controller, Post, Body, HttpCode, HttpStatus, BadRequestException } from '@nestjs/common';
import { ApiTags, ApiOperation, ApiBearerAuth } from '@nestjs/swagger';
import { StorageService } from './storage.service';
import { ConfigService } from '@nestjs/config';

@ApiTags('storage')
@Controller('storage')
@ApiBearerAuth()
public class StorageController {
  constructor(
    private readonly storageService: StorageService,
    private readonly configService: ConfigService,
  ) {}

  @Post('upload-url')
  @HttpCode(HttpStatus.OK)
  @ApiOperation({ summary: 'Generate presigned upload URL' })
  async getUploadUrl(
    @Body() body: { directory: string; contentType: string },
  ) {
    const allowedImageTypes = this.configService.get<string>('ALLOWED_IMAGE_TYPES', '').split(',');
    const allowedModelTypes = this.configService.get<string>('ALLOWED_MODEL_TYPES', '').split(',');
    const allAllowed = [...allowedImageTypes, ...allowedModelTypes];

    if (!this.storageService.validateContentType(body.contentType, allAllowed)) {
      throw new BadRequestException(`File type not allowed: ${body.contentType}`);
    }

    const maxSize = body.directory.startsWith('avatars')
      ? this.configService.get<number>('MAX_AVATAR_FILE_SIZE', 52428800)
      : this.configService.get<number>('MAX_MESSAGE_FILE_SIZE', 10485760);

    return this.storageService.generateUploadUrl(body.directory, body.contentType, maxSize);
  }
}
