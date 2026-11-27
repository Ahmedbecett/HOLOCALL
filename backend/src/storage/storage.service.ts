import { Injectable, Logger, Optional, ServiceUnavailableException } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { v4 as uuidv4 } from 'uuid';
import { FirebaseAdminService } from '../firebase/firebase-admin.service';

@Injectable()
export class StorageService {
  private readonly logger = new Logger(StorageService.name);
  private readonly expiresSeconds: number;

  constructor(
    private readonly configService: ConfigService,
    @Optional() private readonly firebaseAdmin?: FirebaseAdminService,
  ) {
    this.expiresSeconds = this.configService.get<number>('FIREBASE_SIGNED_URL_EXPIRES', 3600);
  }

  /** Generate a short-lived signed POST policy that enforces MIME type and maximum file size. */
  async generateUploadUrl(
    directory: string,
    contentType: string,
    _maxSize: number,
  ): Promise<{ uploadUrl: string; fileKey: string; method: 'POST'; fields: Record<string, string> }> {
    const firebaseAdmin = this.requireFirebaseStorage();
    const safeDirectory = this.normalizeDirectory(directory);
    const extension = this.getExtensionFromContentType(contentType);
    const fileKey = `${safeDirectory}/${uuidv4()}${extension}`;
    const [policy] = await firebaseAdmin.bucket.file(fileKey).generateSignedPostPolicyV4({
      expires: Date.now() + this.expiresSeconds * 1000,
      conditions: [
        ['eq', '$key', fileKey],
        ['eq', '$Content-Type', contentType],
        ['content-length-range', 1, _maxSize],
      ],
      fields: { key: fileKey, 'Content-Type': contentType },
    });

    return { uploadUrl: policy.url, fileKey, method: 'POST', fields: policy.fields };
  }

  /** Get a short-lived signed read URL for a stored asset. */
  async getSignedUrl(fileKey: string, expires?: number): Promise<string> {
    const firebaseAdmin = this.requireFirebaseStorage();
    const safeKey = this.normalizeFileKey(fileKey);
    const [url] = await firebaseAdmin.bucket.file(safeKey).getSignedUrl({
      version: 'v4',
      action: 'read',
      expires: Date.now() + (expires ?? this.expiresSeconds) * 1000,
    });
    return url;
  }

  async deleteFile(fileKey: string): Promise<void> {
    const firebaseAdmin = this.requireFirebaseStorage();
    const safeKey = this.normalizeFileKey(fileKey);
    try {
      await firebaseAdmin.bucket.file(safeKey).delete({ ignoreNotFound: true });
      this.logger.log(`Deleted Firebase Storage object: ${safeKey}`);
    } catch (error) {
      this.logger.error(`Failed to delete Firebase Storage object: ${safeKey}`, error);
      throw error;
    }
  }

  validateContentType(contentType: string, allowedTypes: string[]): boolean {
    return allowedTypes.includes(contentType);
  }

  validateFileSize(fileSize: number, maxSize: number): boolean {
    return fileSize <= maxSize;
  }

  private requireFirebaseStorage(): FirebaseAdminService {
    if (!this.firebaseAdmin) {
      throw new ServiceUnavailableException(
        'Uploads are disabled on the zero-billing MVP. Configure an approved storage provider to enable them.',
      );
    }
    return this.firebaseAdmin;
  }

  private normalizeDirectory(directory: string): string {
    const normalized = directory.replace(/\\/g, '/').replace(/^\/+|\/+$/g, '');
    if (!normalized || normalized.split('/').some((part) => !part || part === '.' || part === '..')) {
      throw new Error('Invalid storage directory');
    }
    return normalized;
  }

  private normalizeFileKey(fileKey: string): string {
    const normalized = fileKey.replace(/\\/g, '/').replace(/^\/+/, '');
    if (!normalized || normalized.split('/').some((part) => !part || part === '.' || part === '..')) {
      throw new Error('Invalid storage object key');
    }
    return normalized;
  }

  private getExtensionFromContentType(contentType: string): string {
    const typeMap: Record<string, string> = {
      'image/jpeg': '.jpg',
      'image/png': '.png',
      'image/webp': '.webp',
      'model/gltf-binary': '.glb',
      'model/gltf-binary+zip': '.glb',
      'application/octet-stream': '',
    };
    return typeMap[contentType] || '';
  }
}
