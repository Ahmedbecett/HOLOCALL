import { Injectable } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { App, cert, getApps, initializeApp } from 'firebase-admin/app';
import { getStorage } from 'firebase-admin/storage';
import { getMessaging, Messaging } from 'firebase-admin/messaging';

@Injectable()
export class FirebaseAdminService {
  readonly app: App;
  readonly bucket: ReturnType<ReturnType<typeof getStorage>['bucket']>;
  readonly messaging: Messaging;

  constructor(config: ConfigService) {
    const projectId = config.getOrThrow<string>('FIREBASE_PROJECT_ID');
    const clientEmail = config.getOrThrow<string>('FIREBASE_CLIENT_EMAIL');
    const privateKey = config.getOrThrow<string>('FIREBASE_PRIVATE_KEY').replace(/\\n/g, '\n');
    const bucketName = config.getOrThrow<string>('FIREBASE_STORAGE_BUCKET');

    const existing = getApps().find((app) => app.name === 'holocall-admin');
    this.app = existing ?? initializeApp({
      credential: cert({ projectId, clientEmail, privateKey }),
      storageBucket: bucketName,
    }, 'holocall-admin');

    this.bucket = getStorage(this.app).bucket(bucketName);
    this.messaging = getMessaging(this.app);
  }
}
