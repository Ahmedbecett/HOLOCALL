import {
  BadRequestException,
  Controller,
  Get,
  Param,
  Post,
  Res,
  StreamableFile,
  UploadedFile,
  UseInterceptors,
} from '@nestjs/common';
import { FileInterceptor } from '@nestjs/platform-express';
import { ApiBearerAuth, ApiOperation, ApiTags } from '@nestjs/swagger';
import { Response } from 'express';
import { CurrentUser } from '../common/decorators/current-user.decorator';
import { MediaService } from './media.service';

/**
 * DB-backed media upload/download (avatars, voice notes).
 * GET requires a valid JWT so media is never publicly crawlable; clients
 * attach `Authorization: Bearer …` (including image loaders via headers map).
 */
@ApiTags('media')
@ApiBearerAuth()
@Controller('media')
export class MediaController {
  constructor(private readonly media: MediaService) {}

  @Post()
  @ApiOperation({ summary: 'Upload media (image/audio ≤3.5MB) → { mediaId, url }' })
  @UseInterceptors(FileInterceptor('file', { limits: { fileSize: 3_500_000 } }))
  async upload(@CurrentUser('id') userId: string, @UploadedFile() file: Express.Multer.File) {
    if (!file) {
      throw new BadRequestException({
        code: 'NO_FILE',
        message: 'multipart field "file" required',
      });
    }
    return this.media.store(userId, file);
  }

  @Get(':id')
  @ApiOperation({ summary: 'Stream stored media bytes (JWT required)' })
  async stream(
    @CurrentUser('id') viewerId: string,
    @Param('id') mediaId: string,
    @Res({ passthrough: true }) res: Response,
  ): Promise<StreamableFile> {
    const row = await this.media.fetch(mediaId, viewerId);
    res.set({
      'Content-Type': row.mime,
      'Content-Length': String(row.size),
      'Cache-Control': 'private, no-store',
      Vary: 'Authorization',
      'Accept-Ranges': 'none',
    });
    return new StreamableFile(Buffer.from(row.data), {
      type: row.mime,
      disposition: 'inline',
    });
  }
}
