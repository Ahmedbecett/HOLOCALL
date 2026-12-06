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
 *    env var holding a Firebase *service account* JSON.
 * 2. FCM_PROJECT_ID + FCM_CLIENT_EMAIL + FCM_PRIVATE_KEY as separate secrets
 *    (the variables declared by render.yaml; older code declared but ignored
 *    these, so pushes silently failed on that deployment path).
 * 3. GOOGLE_APPLICATION_CREDENTIALS pointing at a mounted key file.
 * 4. Application Default Credentials (ADC) — the Cloud Run path: the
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
      const privateKey = this.configService.get<string>('FCM_PRIVATE_KEY');
      const clientEmail = this.configService.get<string>('FCM_CLIENT_EMAIL');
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
      } else if (projectId && clientEmail && privateKey) {
        credential = cert({
          projectId,
          clientEmail,
          // Render dashboard secrets commonly store newlines escaped as \\n.
          privateKey: privateKey.replace(/\\n/g, '\n'),
        });
        mode = 'separate-service-account-secrets';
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
  async sendToTokens(tokens: string[], message: PushMessage): Promise<string[]> {
    if (!this.isEnabled || tokens.length === 0) {
      return [];
    }

    try {
      const response = await this.messaging.sendEachForMulticast({
        tokens,
        notification:
          message.title || message.body ? { title: message.title, body: message.body } : undefined,
        // Data payload keeps incoming-call pushes usable on Android
        // (call UI is driven from `data`, not the notification drawer).
        data: message.data || {},
        android: { priority: 'high' },
      });
      if (response.failureCount > 0) {
        const invalidTokens: string[] = [];
        response.responses.forEach((result: any, index: number) => {
          if (result.success) return;
          const code = result.error?.code || 'unknown';
          this.logger.warn(`FCM delivery failed for token index ${index}: ${code}`);
          if (
            code === 'messaging/registration-token-not-registered' ||
            code === 'messaging/invalid-registration-token' ||
            code === 'messaging/unregistered'
          ) {
            invalidTokens.push(tokens[index]);
          }
        });
        return invalidTokens;
      }
      return [];
    } catch (error) {
      const code = error?.errorInfo?.code || '';
      if (
        code === 'messaging/registration-token-not-registered' ||
        code === 'messaging/unregistered' ||
        code === 'messaging/invalid-registration-token'
      ) {
        return tokens;
      }
      if (!this.loggedAuthError && /credentials|permission|auth/i.test(String(error?.message))) {
        this.loggedAuthError = true;
        this.logger.error(
          'FCM auth/permission error — configure a Firebase service-account JSON or ' +
            'FCM_PROJECT_ID + FCM_CLIENT_EMAIL + FCM_PRIVATE_KEY with Firebase Cloud Messaging access',
        );
      }
      this.logger.warn(`FCM send failed: ${error?.message || error}`);
      return [];
    }
  }
}
