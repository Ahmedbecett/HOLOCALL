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
 * Secrets live ONLY in server environment variables (METERED_TURN_USERNAME /
 * METERED_TURN_PASSWORD) - never in code, Git, or Android build config.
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
    const username = this.configService.get<string>('METERED_TURN_USERNAME');
    const password = this.configService.get<string>('METERED_TURN_PASSWORD');
    const domain =
      this.configService.get<string>('METERED_TURN_DOMAIN') || 'global.relay.metered.ca';

    const iceServers: IceServerConfig[] = [
      { urls: ['stun:stun.relay.metered.ca:80', 'stun:stun.l.google.com:19302'] },
    ];

    if (username && password) {
      iceServers.push(
        { urls: [`turn:${domain}:80`], username, credential: password },
        { urls: [`turn:${domain}:80?transport=tcp`], username, credential: password },
        { urls: [`turn:${domain}:443`], username, credential: password },
        { urls: [`turns:${domain}:443?transport=tcp`], username, credential: password },
      );
      this.logger.log(`ICE config: TURN attached on ${domain} (udp 80/443, tcp 80, tls 443)`);
      return { iceServers, turnAvailable: true, ttlSeconds: 3600 };
    }

    this.logger.warn(
      'ICE config: TURN credentials missing (set METERED_TURN_USERNAME / METERED_TURN_PASSWORD) - serving STUN only',
    );
    return { iceServers, turnAvailable: false, ttlSeconds: 300 };
  }
}
