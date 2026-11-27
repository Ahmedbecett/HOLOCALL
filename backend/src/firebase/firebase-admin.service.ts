import { Injectable } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { App, applicationDefault, getApps, initializeApp } from 'firebase-admin/app';
import { getStorage } from 'firebase-admin/storage';
import { getMessaging, Messaging } from 'firebase-admin/messaging';

@Injectable()
export class FirebaseAdminService {
  readonly app: App;
  readonly bucket: ReturnType<ReturnType<typeof getStorage>['bucket']>;
  readonly messaging: Messaging;

  constructor(config: ConfigService) {
    const projectId = config.getOrThrow<string>('FIREBASE_PROJECT_ID');
    const bucketName = config.getOrThrow<string>('FIREBASE_STORAGE_BUCKET');

    const existing = getApps().find((app) => app.name === 'holocall-admin');
    this.app = existing ?? initializeApp({
      credential: applicationDefault(),
      projectId,
      storageBucket: bucketName,
    }, 'holocall-admin');

    this.bucket = getStorage(this.app).bucket(bucketName);
    this.messaging = getMessaging(this.app);
  }
}
