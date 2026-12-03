import { Injectable, Logger } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';

export interface IceServerConfig {
  urls: string[];
  username?: string;
  credential?: string;
}

export interface IceServersResult {
  iceServers: IceServerConfig[];
  turnAvailable: boolean;
  ttlSeconds: number;
}

/**
 * WebRTC ICE configuration for HOLOCALL calls.
 *
 * Secrets live ONLY in server environment variables (TURN_USERNAME / TURN_PASSWORD
 * or METERED_TURN_USERNAME / METERED_TURN_PASSWORD) - never in code, Git, or Android build config.
 * They are delivered over HTTPS exclusively to authenticated callers
 * (global JwtAuthGuard on /ice-servers) because a WebRTC client must hold
 * TURN credentials at runtime to allocate a relay. Nothing here is ever
 * logged except booleans and the TURN domain.
 *
 * Endpoint list follows Metered's official static-credential layout:
 * STUN :80, TURN UDP :80, TURN TCP :80, TURN UDP :443, TURN TLS :443.
 * The hostname defaults to global.relay.metered.ca and can be overridden
 * per region with METERED_TURN_DOMAIN (no code change needed).
 *
 * Degraded mode: if the credentials are missing we still serve STUN so the
 * endpoint never crashes a call session (calls on permissive NATs work;
 * strict-NAT peers need the TURN envs to be set).
 */
@Injectable()
export class IceService {
  private readonly logger = new Logger(IceService.name);

  constructor(private readonly configService: ConfigService) {}

  getIceServers(): IceServersResult {
    const username =
      this.configService.get<string>('METERED_TURN_USERNAME') ||
      this.configService.get<string>('TURN_USERNAME');
    const password =
      this.configService.get<string>('METERED_TURN_PASSWORD') ||
      this.configService.get<string>('TURN_PASSWORD');
    const domain =
      this.configService.get<string>('METERED_TURN_DOMAIN') || 'global.relay.metered.ca';
    const configuredTurnUrls = (this.configService.get<string>('TURN_SERVER_URL') || '')
      .split(',')
      .map((url) => url.trim())
      .filter((url) => /^turns?:/i.test(url));
    const configuredStunUrls = (
      this.configService.get<string>('STUN_SERVER') || 'stun:stun.l.google.com:19302'
    )
      .split(',')
      .map((url) => url.trim())
      .filter((url) => /^stun:/i.test(url));

    const iceServers: IceServerConfig[] = [
      {
        urls: [...new Set(['stun:stun.relay.metered.ca:80', ...configuredStunUrls])],
      },
    ];

    if (username && password) {
      const turnUrls =
        configuredTurnUrls.length > 0
          ? configuredTurnUrls
          : [
              `turn:${domain}:80`,
              `turn:${domain}:80?transport=tcp`,
              `turn:${domain}:443`,
              `turns:${domain}:443?transport=tcp`,
            ];
      iceServers.push({ urls: turnUrls, username, credential: password });
      this.logger.log(`ICE config: TURN enabled with ${turnUrls.length} relay URL(s)`);
      return { iceServers, turnAvailable: true, ttlSeconds: 3600 };
    }

    this.logger.warn(
      'ICE config: TURN credentials missing (set TURN_USERNAME/TURN_PASSWORD or METERED_TURN_USERNAME/METERED_TURN_PASSWORD) - serving STUN only',
    );
    return { iceServers, turnAvailable: false, ttlSeconds: 300 };
  }
}
