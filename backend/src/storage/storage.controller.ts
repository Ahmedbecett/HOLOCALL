import { Controller, Post, Body, HttpCode, HttpStatus, BadRequestException } from '@nestjs/common';
import { ApiTags, ApiOperation, ApiBearerAuth } from '@nestjs/swagger';
import { StorageService } from './storage.service';
import { ConfigService } from '@nestjs/config';
import { CurrentUser } from '../common/decorators/current-user.decorator';

@ApiTags('storage')
@Controller('storage')
@ApiBearerAuth()
export class StorageController {
  constructor(
    private readonly storageService: StorageService,
    private readonly configService: ConfigService,
  ) {}

  @Post('upload-url')
  @HttpCode(HttpStatus.OK)
  @ApiOperation({ summary: 'Generate presigned upload URL (namespaced to your own user)' })
  async getUploadUrl(
    @CurrentUser('id') userId: string,
    @Body() body: { directory: string; contentType: string },
  ) {
    // Directory must be a clean logical folder name — no path traversal,
    // no writing into another user's namespace. The final object key is
    // always <directory>/<userId>/<uuid><ext> on the server side.
    if (!body?.directory || !/^[a-zA-Z0-9_-]+$/.test(body.directory)) {
      throw new BadRequestException(
        'directory must be a single logical folder name (letters, digits, -, _)',
      );
    }

    const allowedImageTypes = this.configService
      .get<string>('ALLOWED_IMAGE_TYPES', 'image/jpeg,image/png,image/webp')
      .split(',');
    const allowedModelTypes = this.configService
      .get<string>('ALLOWED_MODEL_TYPES', 'model/gltf-binary')
      .split(',');
    const allAllowed = [...allowedImageTypes, ...allowedModelTypes];

    if (!this.storageService.validateContentType(body.contentType, allAllowed)) {
      throw new BadRequestException(`File type not allowed: ${body?.contentType}`);
    }

    const maxSize = body.directory.startsWith('avatars')
      ? this.configService.get<number>('MAX_AVATAR_FILE_SIZE', 52428800)
      : this.configService.get<number>('MAX_MESSAGE_FILE_SIZE', 10485760);

    return this.storageService.generateUploadUrl(
      `${body.directory}/${userId}`,
      body.contentType,
      maxSize,
    );
  }
}
