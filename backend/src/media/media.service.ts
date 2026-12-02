import {
  Injectable,
  BadRequestException,
  ForbiddenException,
  NotFoundException,
  PayloadTooLargeException,
  Logger,
} from '@nestjs/common';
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
    'video/mp4',
    'video/webm',
    'video/3gpp',
    'video/quicktime',
    'application/pdf',
    'text/plain',
    'application/zip',
    'application/x-zip-compressed',
    'text/csv',
    'application/msword',
    'application/vnd.ms-excel',
    'application/vnd.ms-powerpoint',
    'application/rtf',
    'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
    'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
    'application/vnd.openxmlformats-officedocument.presentationml.presentation',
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

    const kind = mime.startsWith('image/')
      ? 'image'
      : mime.startsWith('audio/')
        ? 'audio'
        : mime.startsWith('video/')
          ? 'video'
          : 'file';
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

  async fetch(mediaId: string, viewerId: string) {
    const metadata = await this.prisma.media.findUnique({
      where: { id: mediaId },
      select: { id: true, ownerId: true },
    });
    if (!metadata) throw new NotFoundException('Media not found');
    if (metadata.ownerId === viewerId) return this.fetchStoredMedia(mediaId);

    // A media UUID is not a capability. Allow it only when the viewer is a
    // member of the conversation that contains it, an eligible moment viewer,
    // or is allowed by the linked profile's visibility settings.
    const [sharedMessage, moment, profile] = await Promise.all([
      this.prisma.message.findFirst({
        where: {
          mediaStorageKey: `db:${mediaId}`,
          deletedAt: null,
          conversation: { members: { some: { userId: viewerId } } },
        },
        select: { id: true },
      }),
      this.prisma.moment.findFirst({
        where: { mediaId, expiresAt: { gt: new Date() } },
        select: { userId: true },
      }),
      this.prisma.profile.findFirst({
        where: { profileImageKey: `db:${mediaId}` },
        select: { userId: true, privacySettings: true },
      }),
    ]);
    if (sharedMessage) return this.fetchStoredMedia(mediaId);

    if (moment && moment.userId !== viewerId) {
      const [friendship, block] = await Promise.all([
        this.prisma.friendship.findFirst({
          where: {
            status: 'ACCEPTED',
            OR: [
              { requesterId: viewerId, receiverId: moment.userId },
              { requesterId: moment.userId, receiverId: viewerId },
            ],
          },
          select: { id: true },
        }),
        this.prisma.block.findFirst({
          where: {
            OR: [
              { blockerId: viewerId, blockedUserId: moment.userId },
              { blockerId: moment.userId, blockedUserId: viewerId },
            ],
          },
          select: { id: true },
        }),
      ]);
      if (friendship && !block) return this.fetchStoredMedia(mediaId);
    }

    if (profile && profile.userId !== viewerId) {
      const [friendship, block] = await Promise.all([
        this.prisma.friendship.findFirst({
          where: {
            status: 'ACCEPTED',
            OR: [
              { requesterId: viewerId, receiverId: profile.userId },
              { requesterId: profile.userId, receiverId: viewerId },
            ],
          },
          select: { id: true },
        }),
        this.prisma.block.findFirst({
          where: {
            OR: [
              { blockerId: viewerId, blockedUserId: profile.userId },
              { blockerId: profile.userId, blockedUserId: viewerId },
            ],
          },
          select: { id: true },
        }),
      ]);
      const settings =
        profile.privacySettings && typeof profile.privacySettings === 'object'
          ? (profile.privacySettings as Record<string, unknown>)
          : {};
      const isFriend = Boolean(friendship);
      const requestedVisibility =
        typeof settings.profileVisibility === 'string'
          ? settings.profileVisibility.toLowerCase()
          : 'public';
      const profileVisibility = ['public', 'friends', 'private'].includes(requestedVisibility)
        ? requestedVisibility
        : 'private';
      const requestedImageVisibility =
        typeof settings.profileImageVisibility === 'string'
          ? settings.profileImageVisibility.toLowerCase()
          : profileVisibility;
      const imageVisibility = ['public', 'friends', 'private'].includes(requestedImageVisibility)
        ? requestedImageVisibility
        : 'private';
      const strangersAllowed = settings.allowStrangers !== false;
      const profileVisible =
        profileVisibility === 'public' || (profileVisibility === 'friends' && isFriend);
      const imageVisible =
        (imageVisibility === 'public' && strangersAllowed) ||
        (imageVisibility === 'friends' && isFriend);
      if (!block && profileVisible && imageVisible) return this.fetchStoredMedia(mediaId);
    }

    throw new ForbiddenException('You are not allowed to access this media');
  }

  private async fetchStoredMedia(mediaId: string) {
    const row = await this.prisma.media.findUnique({ where: { id: mediaId } });
    if (!row) throw new NotFoundException('Media not found');
    return row;
  }
}
