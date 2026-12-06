import { Injectable, Logger } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';

interface PushMessage {
  title?: string;
  body?: string;
  data?: Record<string, string>;
}

/**
 * Firebase Cloud Messaging via keyless Application Default Credentials (ADC).
 *
 * Project: holocall-d288b
 * Runtime SA: holocall-runtime@holocall-d288b.iam.gserviceaccount.com
 *
 * Org policy blocks service-account private-key creation, so NO downloaded
 * JSON key is used. The service authenticates as follows:
 *
 * 1. Cloud Run (primary): ADC via metadata server. The runtime SA is
 *    attached to the Cloud Run service (--service-account holocall-runtime).
 *    firebase-admin discovers it automatically through applicationDefault().
 *    Required IAM:
 *      - roles/firebasecloudmessaging.admin on project holocall-d288b
 *        (grants cloudmessaging.messages.create)
 *      - roles/iam.serviceAccountTokenCreator on the SA itself
 *        (grants iam.serviceAccounts.signJwt / signBlob for remote signing)
 *      - iamcredentials.googleapis.com enabled
 *    Set only FCM_PROJECT_ID=holocall-d288b. No JSON file, no private key.
 *
 * 2. Local dev (optional): `gcloud auth application-default login`
 *    creates ADC on your workstation; same code path, same project.
 *
 * 3. Workload Identity Federation (Render → GCP):
 *    If Render must send FCM, create a WIF pool for Render's OIDC or
 *    external-identity and generate an external-account JSON file. Mount it
 *    and point GOOGLE_APPLICATION_CREDENTIALS at it. firebase-admin will
 *    exchange the external token for GCP access via STS. No long-lived
 *    private key. See deploy/cloud-run/wif-for-render.md.
 *    Until WIF is configured, Render gracefully skips push (app still works
 *    via polling fallback IncomingCallWatcher).
 *
 * 4. Legacy (deprecated): FIREBASE_SERVICE_ACCOUNT_JSON / _BASE64
 *    still supported for backward compat but logs a deprecation warning and
 *    will be removed. Org policy already blocks creation of new keys, so
 *    this path is effectively dead for new deploys.
 *
 * Without any ADC, the service stays constructed but every send is skipped
 * with a clear log — nothing crashes and the API keeps working.
 */
@Injectable()
export class FcmService {
  private readonly logger = new Logger(FcmService.name);
  private messaging: any = null;
  private initialized = false;
  private credentialSource: string = 'none';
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

      const projectId =
        this.configService.get<string>('FCM_PROJECT_ID') ||
        this.configService.get<string>('GOOGLE_CLOUD_PROJECT') ||
        this.configService.get<string>('GCP_PROJECT_ID') ||
        this.configService.get<string>('GCLOUD_PROJECT') ||
        process.env.GOOGLE_CLOUD_PROJECT ||
        process.env.GCP_PROJECT ||
        undefined;

      // Explicit external-account file for WIF (Render → GCP)
      const wifCredentialsPath = this.configService.get<string>('GOOGLE_APPLICATION_CREDENTIALS')?.trim();

      // Legacy JSON path — deprecated, but kept for compat until removed
      const rawJson = this.configService.get<string>('FIREBASE_SERVICE_ACCOUNT_JSON');
      const b64Json = this.configService.get<string>('FIREBASE_SERVICE_ACCOUNT_JSON_BASE64');

      let credential: any;
      let mode: string;

      if (rawJson || b64Json) {
        this.logger.warn(
          'DEPRECATED: FIREBASE_SERVICE_ACCOUNT_JSON is set. Org policy blocks private-key creation; ' +
            'migrate to ADC (FCM_PROJECT_ID=holocall-d288b on Cloud Run) or WIF. This path will be removed.',
        );
        const json = JSON.parse(
          b64Json ? Buffer.from(b64Json, 'base64').toString('utf8') : (rawJson as string),
        );
        credential = cert(json);
        mode = 'service-account-json (deprecated, env secret)';
      } else if (wifCredentialsPath) {
        // WIF external-account file — firebase-admin will use STS exchange
        credential = applicationDefault();
        mode = `WIF (GOOGLE_APPLICATION_CREDENTIALS=${wifCredentialsPath})`;
      } else {
        credential = applicationDefault();
        mode = 'ADC (metadata server / gcloud auth application-default)';
      }

      // Detect environment for clearer logs
      const isCloudRun = !!process.env.K_SERVICE || !!process.env.CLOUD_RUN_JOB;
      const isGcpMetadata =
        !!process.env.GCE_METADATA_HOST || !!process.env.GCP_PROJECT || !!process.env.GOOGLE_CLOUD_PROJECT;

      if (getApps().length === 0) {
        initializeApp({
          credential,
          ...(projectId ? { projectId } : {}),
        });
      }

      this.messaging = getMessaging();
      this.initialized = true;
      this.credentialSource = mode;

      if (!projectId) {
        this.logger.warn(
          `FCM initialized via ${mode} but FCM_PROJECT_ID is not set — set FCM_PROJECT_ID=holocall-d288b. ` +
            `Cloud Run will use GOOGLE_CLOUD_PROJECT automatically, but explicit projectId is recommended.`,
        );
      } else {
        const envHint = isCloudRun ? 'Cloud Run' : isGcpMetadata ? 'GCP' : 'non-GCP';
        this.logger.log(`FCM initialized via ${mode} for project ${projectId} [${envHint}]`);
      }
    } catch (error) {
      this.messaging = null;
      this.initialized = false;
      this.credentialSource = 'none';
      const msg = (error as Error)?.message || String(error);
      // ADC not available is expected on Render/local without credentials
      if (/Could not load the default credentials|ENOENT.*credentials|metadata.*not available/i.test(msg)) {
        this.logger.log(
          `FCM unavailable (ADC not configured) — push will be skipped. ` +
            `On Cloud Run ensure service is deployed with --service-account holocall-runtime@holocall-d288b.iam.gserviceaccount.com ` +
            `and FCM_PROJECT_ID=holocall-d288b. See deploy/cloud-run/wif-for-render.md for Render WIF.`,
        );
      } else {
        this.logger.warn(`FCM unavailable (push will be skipped): ${msg}`);
      }
    }
  }

  get isEnabled(): boolean {
    return this.initialized && this.messaging !== null;
  }

  get credentialMode(): string {
    return this.credentialSource;
  }

  /**
   * Non-secret diagnostics for health checks and admin endpoints.
   * Never exposes tokens, keys, or credentials.
   */
  getDiagnostics(): {
    enabled: boolean;
    projectId: string | null;
    credentialSource: string;
    isCloudRun: boolean;
    hasMetadataServer: boolean;
  } {
    const projectId =
      this.configService.get<string>('FCM_PROJECT_ID') ||
      this.configService.get<string>('GOOGLE_CLOUD_PROJECT') ||
      this.configService.get<string>('GCP_PROJECT_ID') ||
      process.env.GOOGLE_CLOUD_PROJECT ||
      null;

    return {
      enabled: this.isEnabled,
      projectId,
      credentialSource: this.credentialSource,
      isCloudRun: !!process.env.K_SERVICE,
      hasMetadataServer: !!process.env.GCE_METADATA_HOST || !!process.env.GCP_PROJECT,
    };
  }

  /**
   * Lightweight permission probe without sending to a real device.
   * Tries to validate credentials by attempting a dry-run send to an
   * invalid token. Permission errors (403 / permission-denied) indicate
   * missing IAM; invalid-argument indicates credentials are valid.
   * Never throws — returns diagnostic object.
   */
  async probePermissions(): Promise<{
    enabled: boolean;
    projectId: string | null;
    credentialSource: string;
    canAttemptSend: boolean;
    permissionCheck: string;
    hasMessagingAdmin: boolean | null;
    hasTokenCreator: boolean | null;
    hint: string;
  }> {
    const diag = this.getDiagnostics();

    if (!this.isEnabled) {
      return {
        ...diag,
        canAttemptSend: false,
        permissionCheck: 'skipped (FCM not initialized)',
        hasMessagingAdmin: null,
        hasTokenCreator: null,
        hint: 'FCM not initialized. On Cloud Run: ensure FCM_PROJECT_ID=holocall-d288b and service deployed with holocall-runtime SA. On Render: push is intentionally skipped (polling fallback active) or configure WIF per deploy/cloud-run/wif-for-render.md.',
      };
    }

    try {
      // Dry-run with invalid token: valid credentials => invalid-argument,
      // missing IAM => permission-denied / 403
      await this.messaging.send({
        token: 'invalid-token-for-permission-probe-only',
        data: { probe: '1' },
        android: { priority: 'normal' },
      });
      // Should not reach here with invalid token; if it does, treat as success
      return {
        ...diag,
        canAttemptSend: true,
        permissionCheck: 'unexpected success with invalid token (credentials appear valid)',
        hasMessagingAdmin: true,
        hasTokenCreator: true,
        hint: 'Credentials appear valid (unexpected probe success).',
      };
    } catch (error: any) {
      const code = error?.errorInfo?.code || error?.code || '';
      const msg = String(error?.message || error);
      const isInvalidToken =
        code === 'messaging/invalid-registration-token' ||
        code === 'messaging/invalid-argument' ||
        /invalid.*token|invalid.*argument/i.test(msg);
      const isPermissionDenied =
        code === 'messaging/permission-denied' ||
        /permission.*denied|403|PERMISSION_DENIED|not.*authorized/i.test(msg);
      const isAuthError = /credentials|unauthenticated|UNAUTHENTICATED|auth/i.test(msg);

      if (isInvalidToken) {
        return {
          ...diag,
          canAttemptSend: true,
          permissionCheck: 'passed (invalid-argument as expected — credentials valid)',
          hasMessagingAdmin: true,
          hasTokenCreator: true,
          hint: 'FCM credentials valid: probe correctly rejected invalid token. Ready to send real pushes.',
        };
      }
      if (isPermissionDenied) {
        return {
          ...diag,
          canAttemptSend: false,
          permissionCheck: `failed: permission-denied (${code || msg.slice(0, 120)})`,
          hasMessagingAdmin: false,
          hasTokenCreator: null,
          hint:
            'Missing IAM: ensure holocall-runtime@holocall-d288b.iam.gserviceaccount.com has ' +
            'roles/firebasecloudmessaging.admin (project) and roles/iam.serviceAccountTokenCreator (on itself). ' +
            'Run deploy/cloud-run/00-prepare-iam.sh and enable iamcredentials.googleapis.com.',
        };
      }
      if (isAuthError) {
        return {
          ...diag,
          canAttemptSend: false,
          permissionCheck: `failed: auth error (${code || msg.slice(0, 120)})`,
          hasMessagingAdmin: null,
          hasTokenCreator: false,
          hint:
            'ADC auth failed: on Cloud Run ensure --service-account holocall-runtime@holocall-d288b.iam.gserviceaccount.com; ' +
            'locally run gcloud auth application-default login with project holocall-d288b.',
        };
      }
      return {
        ...diag,
        canAttemptSend: false,
        permissionCheck: `unknown: ${code || msg.slice(0, 150)}`,
        hasMessagingAdmin: null,
        hasTokenCreator: null,
        hint: 'Unexpected probe result — check logs and IAM.',
      };
    }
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
    } catch (error: any) {
      const code = error?.errorInfo?.code || '';
      if (code === 'messaging/unregistered' || code === 'messaging/invalid-registration-token') {
        return; // stale tokens are handled by re-registration, not an error
      }
      if (!this.loggedAuthError && /credentials|permission|auth/i.test(String(error?.message))) {
        this.loggedAuthError = true;
        this.logger.error(
          'FCM auth/permission error — on Cloud Run ensure holocall-runtime@holocall-d288b.iam.gserviceaccount.com has ' +
            'roles/firebasecloudmessaging.admin and roles/iam.serviceAccountTokenCreator (see deploy/cloud-run/00-prepare-iam.sh)',
        );
      }
      this.logger.warn(`FCM send failed: ${error?.message || error}`);
    }
  }
}
