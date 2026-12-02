import { Injectable, Logger, ServiceUnavailableException } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import {
  S3Client,
  PutObjectCommand,
  GetObjectCommand,
  DeleteObjectCommand,
} from '@aws-sdk/client-s3';
import { getSignedUrl } from '@aws-sdk/s3-request-presigner';
import { v4 as uuidv4 } from 'uuid';

@Injectable()
export class StorageService {
  private readonly logger = new Logger(StorageService.name);
  private readonly s3Client: S3Client;
  private readonly bucket: string;
  private readonly presignedUrlExpires: number;

  /** True only when all S3_* variables are present; drives graceful 503s. */
  readonly isConfigured: boolean;

  constructor(private readonly configService: ConfigService) {
    const endpoint = this.configService.get<string>('S3_ENDPOINT');
    const accessKey = this.configService.get<string>('S3_ACCESS_KEY', '');
    const secretKey = this.configService.get<string>('S3_SECRET_KEY', '');
    const bucket = this.configService.get<string>('S3_BUCKET');

    // Same degradation pattern as FcmService: a missing storage config must
    // never take the server down (validation made S3_* optional exactly for
    // this). Upload-related endpoints answer 503 with a clear message until
    // Supabase S3 credentials are added to the host.
    this.isConfigured = Boolean(endpoint && accessKey && secretKey && bucket);
    if (!this.isConfigured) {
      this.logger.warn('S3 storage NOT configured — upload endpoints will return 503');
    }

    this.s3Client = new S3Client({
      region: this.configService.get<string>('S3_REGION', 'auto'),
      endpoint,
      // Supabase Storage's S3 gateway (https://<ref>.supabase.co/storage/v1/s3)
      // serves buckets under the endpoint path only — path-style addressing is
      // required. R2 and other S3-compatible providers support both styles, so
      // this stays compatible with them too.
      forcePathStyle: true,
      credentials: {
        accessKeyId: accessKey,
        secretAccessKey: secretKey,
      },
    });

    this.bucket = bucket || 'holocall-assets';
    this.presignedUrlExpires = this.configService.get<number>('S3_PRESIGNED_URL_EXPIRES', 3600);
  }

  /**
   * Generate a presigned upload URL for client-side direct upload.
   */
  async generateUploadUrl(
    directory: string,
    contentType: string,
    _maxSize: number,
  ): Promise<{ uploadUrl: string; fileKey: string }> {
    if (!this.isConfigured) {
      throw new ServiceUnavailableException(
        'Storage not configured — add S3_* environment variables to enable uploads',
      );
    }

    const extension = this.getExtensionFromContentType(contentType);
    const fileKey = `${directory}/${uuidv4()}${extension}`;

    const command = new PutObjectCommand({
      Bucket: this.bucket,
      Key: fileKey,
      ContentType: contentType,
    });

    const uploadUrl = await getSignedUrl(this.s3Client, command, {
      expiresIn: this.presignedUrlExpires,
    });

    return { uploadUrl, fileKey };
  }

  /**
   * Get a presigned URL for downloading a file.
   * Works with private buckets (Supabase/R2): access is granted only through
   * these short-lived signed URLs — there are no public objects.
   */
  async getSignedUrl(fileKey: string, expires?: number): Promise<string> {
    if (!this.isConfigured) {
      throw new ServiceUnavailableException(
        'Storage not configured — add S3_* environment variables to enable uploads',
      );
    }

    const command = new GetObjectCommand({
      Bucket: this.bucket,
      Key: fileKey,
      ResponseContentDisposition: 'inline',
    });

    return getSignedUrl(this.s3Client, command, {
      expiresIn: expires || this.presignedUrlExpires,
    });
  }

  /**
   * Server-side upload of a buffer (used by the default avatar pipeline).
   */
  async putObject(fileKey: string, body: Buffer | Uint8Array, contentType: string): Promise<void> {
    if (!this.isConfigured) {
      throw new ServiceUnavailableException(
        'Storage not configured — add S3_* environment variables to enable uploads',
      );
    }

    await this.s3Client.send(
      new PutObjectCommand({
        Bucket: this.bucket,
        Key: fileKey,
        Body: body,
        ContentType: contentType,
      }),
    );
  }

  /**
   * Read an object back (server-side reads, e.g. AI analysis of uploaded
   * photos). Not exposed through the public API — clients keep using the
   * presigned upload/download URLs.
   */
  async getObject(fileKey: string): Promise<{ body: Buffer; contentType?: string }> {
    if (!this.isConfigured) {
      throw new ServiceUnavailableException(
        'Storage not configured — add S3_* environment variables to enable uploads',
      );
    }

    const response = await this.s3Client.send(
      new GetObjectCommand({ Bucket: this.bucket, Key: fileKey }),
    );

    const bytes = response.Body
      ? Buffer.from(
          await (response.Body as { transformToByteArray?: () => Promise<Uint8Array> })
            .transformToByteArray!(),
        )
      : Buffer.alloc(0);

    return { body: bytes, contentType: response.ContentType };
  }

  /**
   * Delete a file from storage.
   */
  async deleteFile(fileKey: string): Promise<void> {
    if (!this.isConfigured) {
      throw new ServiceUnavailableException(
        'Storage not configured — add S3_* environment variables to enable uploads',
      );
    }

    const command = new DeleteObjectCommand({
      Bucket: this.bucket,
      Key: fileKey,
    });

    try {
      await this.s3Client.send(command);
      this.logger.log(`Deleted file: ${fileKey}`);
    } catch (error) {
      this.logger.error(`Failed to delete file: ${fileKey}`, error);
      throw error;
    }
  }

  /**
   * Validate file type against allowed types.
   */
  validateContentType(contentType: string, allowedTypes: string[]): boolean {
    return allowedTypes.includes(contentType);
  }

  /**
   * Validate file size.
   */
  validateFileSize(fileSize: number, maxSize: number): boolean {
    return fileSize <= maxSize;
  }

  private getExtensionFromContentType(contentType: string): string {
    const typeMap: Record<string, string> = {
      'image/jpeg': '.jpg',
      'image/png': '.png',
      'image/webp': '.webp',
      'model/gltf-binary': '.glb',
      'application/octet-stream': '',
    };
    return typeMap[contentType] || '';
  }
}
