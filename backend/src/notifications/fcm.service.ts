import { Injectable, Logger } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';

interface PushMessage {
  title?: string;
  body?: string;
  data?: Record<string, string>;
}

/**
 * Firebase Cloud Messaging service that authenticates through
 * Application Default Credentials (ADC) — NO JSON private key is used.
 *
 * How it authenticates:
 *  - Cloud Run / GCP: the runtime identity (holocall-runtime) is discovered
 *    automatically from the metadata server; remote signing is done by the
 *    IAM Credentials API (requires roles/iam.serviceAccountTokenCreator on
 *    the runtime SA itself, and roles/firebasecloudmessaging.admin for send).
 *  - Local dev (optional): `gcloud auth application-default login`.
 *  - Without any ADC environment (e.g. Render today): the service stays
 *    constructed but every send fails softly and is logged — nothing crashes.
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
      const { initializeApp, applicationDefault, getApps } = require('firebase-admin/app');
      // eslint-disable-next-line @typescript-eslint/no-var-requires
      const { getMessaging } = require('firebase-admin/messaging');

      const projectId = this.configService.get<string>('FCM_PROJECT_ID');

      if (getApps().length === 0) {
        initializeApp({
          credential: applicationDefault(),
          ...(projectId ? { projectId } : {}),
        });
      }

      this.messaging = getMessaging();
      this.initialized = true;
      this.logger.log('FCM initialized via applicationDefault() (ADC, no JSON key)');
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
