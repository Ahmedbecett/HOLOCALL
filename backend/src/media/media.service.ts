import { Injectable, BadRequestException, PayloadTooLargeException, Logger } from '@nestjs/common';
import { PrismaService } from '../common/prisma/prisma.service';

/**
 * DB-backed media storage.
 *
 * Rationale: the S3/Supabase StorageService stays unconfigured on the current
 * Vercel deployment (no S3_* env vars) and would answer 503 for every upload.
 * Media (avatars ≤2MB, voice notes ≤3.5MB) is stored as Postgres bytea instead
 * — zero extra services, works on serverless, instant to serve.
 *
 * Limits are chosen under Vercel's ~4.5MB request-body cap: 3.5MB per file.
 */
@Injectable()
export class MediaService {
  private readonly logger = new Logger(MediaService.name);

  static readonly MAX_BYTES = 3_500_000; // 3.5 MB — under Vercel's body cap

  static readonly ALLOWED_MIME = [
    'image/jpeg',
    'image/png',
    'image/webp',
    'audio/aac',
    'audio/mp4',
    'audio/mpeg',
    'audio/ogg',
    'audio/wav',
    'audio/webm',
  ];

  constructor(private readonly prisma: PrismaService) {}

  async store(ownerId: string, file: Express.Multer.File) {
    if (!file || !file.buffer || file.buffer.length === 0) {
      throw new BadRequestException({ code: 'EMPTY_FILE', message: 'No file received.' });
    }
    const mime = (file.mimetype || 'application/octet-stream').toLowerCase();
    if (!MediaService.ALLOWED_MIME.includes(mime)) {
      throw new BadRequestException({
        code: 'BAD_MIME',
        message: `Unsupported media type: ${mime}`,
      });
    }
    if (file.buffer.length > MediaService.MAX_BYTES) {
      throw new PayloadTooLargeException({
        code: 'TOO_LARGE',
        message: `Max ${MediaService.MAX_BYTES} bytes.`,
      });
    }

    const kind = mime.startsWith('image/') ? 'image' : 'audio';
    const row = await this.prisma.media.create({
      data: {
        ownerId,
        kind,
        mime,
        size: file.buffer.length,
        data: file.buffer,
      },
    });

    this.logger.log(`media stored: ${row.id} kind=${kind} bytes=${file.buffer.length}`);
    return {
      mediaId: row.id,
      kind,
      mime,
      size: row.size,
      url: `/api/v1/media/${row.id}`,
    };
  }

  async fetch(mediaId: string) {
    const row = await this.prisma.media.findUnique({ where: { id: mediaId } });
    if (!row) {
      throw new BadRequestException({ code: 'NOT_FOUND', message: 'Media not found.' });
    }
    return row;
  }
}
