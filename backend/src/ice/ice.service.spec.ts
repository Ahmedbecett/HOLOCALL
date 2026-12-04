import { ConfigService } from '@nestjs/config';
import { IceService } from './ice.service';

describe('IceService', () => {
  const build = (values: Record<string, string>) => {
    const config = {
      get: (key: string) => values[key],
    } as unknown as ConfigService;
    return new IceService(config);
  };

  it('serves a usable STUN-only configuration when TURN credentials are absent', () => {
    const result = build({ STUN_SERVER: 'stun:stun.example.com:3478' }).getIceServers();

    expect(result.turnAvailable).toBe(false);
    expect(result.ttlSeconds).toBe(300);
    expect(result.iceServers).toEqual([
      { urls: ['stun:stun.relay.metered.ca:80', 'stun:stun.example.com:3478'] },
    ]);
  });

  it('uses the generic TURN env names declared by Render for authenticated relay', () => {
    const result = build({
      STUN_SERVER: 'stun:stun.example.com:3478',
      TURN_SERVER_URL: 'turn:turn.example.com:3478,turns:turn.example.com:5349',
      TURN_USERNAME: 'runtime-user',
      TURN_PASSWORD: 'runtime-password',
    }).getIceServers();

    expect(result.turnAvailable).toBe(true);
    expect(result.ttlSeconds).toBe(3600);
    expect(result.iceServers).toContainEqual({
      urls: ['turn:turn.example.com:3478', 'turns:turn.example.com:5349'],
      username: 'runtime-user',
      credential: 'runtime-password',
    });
  });

  it('supports server-only Metered credentials with the default relay URLs', () => {
    const result = build({
      METERED_TURN_DOMAIN: 'relay.example.com',
      METERED_TURN_USERNAME: 'metered-user',
      METERED_TURN_PASSWORD: 'metered-secret',
    }).getIceServers();

    expect(result.turnAvailable).toBe(true);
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
});
