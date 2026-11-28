import { Injectable, Logger } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';

interface PushMessage {
  title?: string;
  body?: string;
  data?: Record<string, string>;
}

/**
 * Firebase Cloud Messaging service with three credential modes, tried in
 * order — NO key is ever hardcoded or committed to Git:
 *
 * 1. FIREBASE_SERVICE_ACCOUNT_JSON (or FIREBASE_SERVICE_ACCOUNT_JSON_BASE64)
 *    env var holding a Firebase *service account* JSON — set it as a secret
 *    in the Render dashboard ("Environment" tab). This makes push work on
 *    Render TODAY, free (FCM itself has no per-send cost).
 * 2. GOOGLE_APPLICATION_CREDENTIALS pointing at a mounted key file.
 * 3. Application Default Credentials (ADC) — the Cloud Run path: the
 *    holocall-runtime identity is discovered from the metadata server and
 *    signs remotely via IAM Credentials (roles/iam.serviceAccountTokenCreator
 *    + roles/firebasecloudmessaging.admin).
 *
 * Without any of these, the service stays constructed but every send fails
 * softly and is logged — nothing crashes and the API keeps working.
 */
@Injectable()
export class FcmService {
  private readonly logger = new Logger(FcmService.name);
  private messaging: any = null;
  private initialized = false;
  private loggedAuthError = false;

  constructor(private readonly configService: ConfigService) {
    this.init();
  }

  private init(): void {
    try {
      // eslint-disable-next-line @typescript-eslint/no-var-requires
      const { initializeApp, applicationDefault, cert, getApps } = require('firebase-admin/app');
      // eslint-disable-next-line @typescript-eslint/no-var-requires
      const { getMessaging } = require('firebase-admin/messaging');

      const projectId = this.configService.get<string>('FCM_PROJECT_ID');
      let credential: any;
      let mode = 'ADC';

      const rawJson = this.configService.get<string>('FIREBASE_SERVICE_ACCOUNT_JSON');
      const b64Json = this.configService.get<string>('FIREBASE_SERVICE_ACCOUNT_JSON_BASE64');

      if (rawJson || b64Json) {
        const json = JSON.parse(
          b64Json ? Buffer.from(b64Json, 'base64').toString('utf8') : (rawJson as string),
        );
        credential = cert(json);
        mode = 'service-account-json (env secret)';
      } else {
        credential = applicationDefault();
      }

      if (getApps().length === 0) {
        initializeApp({
          credential,
          ...(projectId ? { projectId } : {}),
        });
      }

      this.messaging = getMessaging();
      this.initialized = true;
      this.logger.log(`FCM initialized via ${mode}`);
    } catch (error) {
      this.messaging = null;
      this.initialized = false;
      this.logger.warn(`FCM unavailable (push will be skipped): ${error?.message || error}`);
    }
  }

  get isEnabled(): boolean {
    return this.initialized && this.messaging !== null;
  }

  /**
   * Send a push notification to a set of device tokens.
   * Failures are logged but never thrown — push delivery must not break the
   * primary request flow.
   */
  async sendToTokens(tokens: string[], message: PushMessage): Promise<void> {
    if (!this.isEnabled || tokens.length === 0) {
      return;
    }

    try {
      await this.messaging.sendEachForMulticast({
        tokens,
        notification:
          message.title || message.body ? { title: message.title, body: message.body } : undefined,
        // Data payload keeps incoming-call pushes usable on Android
        // (call UI is driven from `data`, not the notification drawer).
        data: message.data || {},
        android: { priority: 'high' },
      });
    } catch (error) {
      const code = error?.errorInfo?.code || '';
      if (code === 'messaging/unregistered' || code === 'messaging/invalid-registration-token') {
        return; // stale tokens are handled by re-registration, not an error
      }
      if (!this.loggedAuthError && /credentials|permission|auth/i.test(String(error?.message))) {
        this.loggedAuthError = true;
        this.logger.error(
          'FCM auth/permission error — on Cloud Run ensure holocall-runtime has ' +
            'roles/firebasecloudmessaging.admin and roles/iam.serviceAccountTokenCreator',
        );
      }
      this.logger.warn(`FCM send failed: ${error?.message || error}`);
    }
  }
}
