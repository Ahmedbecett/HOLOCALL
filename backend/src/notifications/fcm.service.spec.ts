import { ConfigService } from '@nestjs/config';
import { applicationDefault, cert, getApps } from 'firebase-admin/app';
import { FcmService } from './fcm.service';

jest.mock('firebase-admin/app', () => ({
  applicationDefault: jest.fn(() => ({ mode: 'adc' })),
  cert: jest.fn((value) => ({ serviceAccount: value })),
  getApps: jest.fn(() => []),
  initializeApp: jest.fn(),
}));
jest.mock('firebase-admin/messaging', () => ({
  getMessaging: jest.fn(() => ({ sendEachForMulticast: jest.fn() })),
}));

function config(values: Record<string, string | undefined>): ConfigService {
  return {
    get: (key: string) => values[key],
  } as unknown as ConfigService;
}

describe('FcmService credentials', () => {
  beforeEach(() => jest.clearAllMocks());

  it('uses the separate service-account secrets declared for Render', () => {
    const service = new FcmService(
      config({
        FCM_PROJECT_ID: 'holocall-test',
        FCM_CLIENT_EMAIL: 'firebase-admin@example.test',
        FCM_PRIVATE_KEY: 'line-one\\nline-two',
      }),
    );

    expect(service.isEnabled).toBe(true);
    expect(cert).toHaveBeenCalledWith({
      projectId: 'holocall-test',
      clientEmail: 'firebase-admin@example.test',
      privateKey: 'line-one\nline-two',
    });
    expect(applicationDefault).not.toHaveBeenCalled();
  });

  it('returns expired device tokens for cleanup after partial delivery failures', async () => {
    const service = new FcmService(
      config({
        FCM_PROJECT_ID: 'holocall-test',
        FCM_CLIENT_EMAIL: 'firebase-admin@example.test',
        FCM_PRIVATE_KEY: 'test-private-key',
      }),
    );
    const { getMessaging } = require('firebase-admin/messaging');
    const messaging = getMessaging.mock.results[0].value;
    messaging.sendEachForMulticast.mockResolvedValue({
      failureCount: 1,
      responses: [
        { success: true },
        { success: false, error: { code: 'messaging/registration-token-not-registered' } },
      ],
    });

    await expect(
      service.sendToTokens(['active-token', 'expired-token'], { data: { type: 'MESSAGE' } }),
    ).resolves.toEqual(['expired-token']);
  });

  it('prefers a service-account JSON secret over ADC', () => {
    const service = new FcmService(
      config({
        FIREBASE_SERVICE_ACCOUNT_JSON: JSON.stringify({
          project_id: 'holocall-test',
          client_email: 'firebase-admin@example.test',
          private_key: 'test-private-key',
        }),
      }),
    );

    expect(service.isEnabled).toBe(true);
    expect(cert).toHaveBeenCalledWith({
      project_id: 'holocall-test',
      client_email: 'firebase-admin@example.test',
      private_key: 'test-private-key',
    });
    expect(applicationDefault).not.toHaveBeenCalled();
  });
});
