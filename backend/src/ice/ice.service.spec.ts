import { createHmac } from 'crypto';
import { ConfigService } from '@nestjs/config';
import { IceService } from './ice.service';

describe('IceService', () => {
  const build = (values: Record<string, string | number>) => {
    const config = {
      get: (key: string) => values[key],
    } as unknown as ConfigService;
    return new IceService(config);
  };

  it('serves a usable STUN-only configuration when TURN credentials are absent', () => {
    const result = build({ STUN_SERVER: 'stun:stun.example.com:3478' }).getIceServers();

    expect(result.turnAvailable).toBe(false);
    expect(result.provider).toBe('stun-only');
    expect(result.ttlSeconds).toBe(300);
    // Robust STUN pool: public Google + Cloudflare + Metered + custom
    expect(result.iceServers[0].urls).toEqual(
      expect.arrayContaining([
        'stun:stun.relay.metered.ca:80',
        'stun:stun.example.com:3478',
        'stun:stun.l.google.com:19302',
        'stun:stun1.l.google.com:19302',
      ]),
    );
  });

  it('uses the generic TURN env names for authenticated relay', () => {
    const result = build({
      STUN_SERVER: 'stun:stun.example.com:3478',
      TURN_SERVER_URL: 'turn:turn.example.com:3478,turns:turn.example.com:5349',
      TURN_USERNAME: 'runtime-user',
      TURN_PASSWORD: 'runtime-password',
    }).getIceServers('user-1');

    expect(result.turnAvailable).toBe(true);
    expect(result.provider).toBe('static-turn');
    expect(result.ttlSeconds).toBe(3600);
    expect(result.iceServers).toContainEqual({
      urls: ['turn:turn.example.com:3478', 'turns:turn.example.com:5349'],
      username: 'runtime-user',
      credential: 'runtime-password',
    });
  });

  it('supports server-only Metered credentials with the default UDP/TCP/TLS relay URLs', () => {
    const result = build({
      METERED_TURN_DOMAIN: 'relay.example.com',
      METERED_TURN_USERNAME: 'metered-user',
      METERED_TURN_PASSWORD: 'metered-secret',
    }).getIceServers('user-2');

    expect(result.turnAvailable).toBe(true);
    expect(result.provider).toBe('metered');
    expect(result.iceServers).toContainEqual({
      urls: [
        'turn:relay.example.com:80',
        'turn:relay.example.com:80?transport=tcp',
        'turn:relay.example.com:443',
        'turns:relay.example.com:443?transport=tcp',
      ],
      username: 'metered-user',
      credential: 'metered-secret',
    });
  });

  it('generates RFC 5389 time-limited HMAC-SHA1 credentials for coturn', () => {
    const secret = 'super-secret-coturn-key';
    const service = build({
      TURN_STATIC_AUTH_SECRET: secret,
      TURN_SERVER_URL: 'turn:coturn.holocall.app:3478,turns:coturn.holocall.app:5349?transport=tcp',
      TURN_TTL_SECONDS: 1800,
    });

    const result = service.getIceServers('user-99');
    expect(result.turnAvailable).toBe(true);
    expect(result.provider).toBe('coturn-hmac');
    expect(result.ttlSeconds).toBe(1800);

    const turnEntry = result.iceServers.find((s) => s.username);
    expect(turnEntry).toBeDefined();
    expect(turnEntry!.username).toMatch(/^\d+:user-99$/);

    const expectedCredential = createHmac('sha1', secret)
      .update(turnEntry!.username!)
      .digest('base64');
    expect(turnEntry!.credential).toBe(expectedCredential);
  });

  it('enforces per-user hourly TURN credential quota and reports telemetry', () => {
    const service = build({
      METERED_TURN_USERNAME: 'u',
      METERED_TURN_PASSWORD: 'p',
      TURN_MAX_CREDENTIALS_PER_HOUR: 2,
    });

    expect(service.getIceServers('heavy-user').turnAvailable).toBe(true);
    expect(service.getIceServers('heavy-user').turnAvailable).toBe(true);

    const third = service.getIceServers('heavy-user');
    expect(third.turnAvailable).toBe(false);
    expect(third.quotaExceeded).toBe(true);

    // Other users are unaffected
    expect(service.getIceServers('other-user').turnAvailable).toBe(true);

    const stats = service.getUsageStats();
    expect(stats.turnConfigured).toBe(true);
    expect(stats.provider).toBe('metered');
    expect(stats.totalGrants).toBe(3);
    expect(stats.grantsLastHour).toBe(3);
    expect(stats.quotaBlocks).toBe(1);
  });
});
