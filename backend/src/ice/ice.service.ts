import { Injectable, Logger } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { createHmac } from 'crypto';

export interface IceServerConfig {
  urls: string[];
  username?: string;
  credential?: string;
}

export interface IceServersResult {
  iceServers: IceServerConfig[];
  turnAvailable: boolean;
  ttlSeconds: number;
  provider?: 'coturn-hmac' | 'metered' | 'static-turn' | 'stun-only';
  quotaExceeded?: boolean;
}

export interface TurnUsageStats {
  turnConfigured: boolean;
  provider: 'coturn-hmac' | 'metered' | 'static-turn' | 'stun-only';
  grantsLastHour: number;
  totalGrants: number;
  quotaBlocks: number;
  maxCredentialsPerUserPerHour: number;
}

const DEFAULT_TTL_SECONDS = 3600;
const DEFAULT_MAX_CREDENTIALS_PER_HOUR = 60;
const ONE_HOUR_MS = 60 * 60 * 1000;

/**
 * WebRTC ICE configuration for HOLOCALL calls.
 *
 * Secrets live ONLY in server environment variables (TURN_STATIC_AUTH_SECRET,
 * METERED_TURN_USERNAME/METERED_TURN_PASSWORD, or TURN_USERNAME/TURN_PASSWORD)
 * — never in code, Git, or Android build config.
 *
 * Supported TURN backends (in priority order):
 *  1. Self-hosted coturn with RFC 5389 time-limited HMAC-SHA1 credentials
 *     (`TURN_STATIC_AUTH_SECRET` + `TURN_SERVER_URL` or `METERED_TURN_DOMAIN`).
 *  2. Metered TURN (`METERED_TURN_USERNAME` + `METERED_TURN_PASSWORD`).
 *  3. Generic static TURN (`TURN_SERVER_URL` + `TURN_USERNAME` + `TURN_PASSWORD`).
 *
 * Cost protection: tracks per-user credential requests over a 1-hour sliding
 * window (`TURN_MAX_CREDENTIALS_PER_HOUR`, default 60). Callers exceeding the
 * quota gracefully degrade to STUN-only (`quotaExceeded: true`) instead of
 * driving unbounded relay bandwidth charges.
 */
@Injectable()
export class IceService {
  private readonly logger = new Logger(IceService.name);
  private readonly userGrants = new Map<string, number[]>();
  private totalGrants = 0;
  private quotaBlocks = 0;

  constructor(private readonly configService: ConfigService) {}

  getIceServers(userId?: string): IceServersResult {
    const staticAuthSecret = this.configService.get<string>('TURN_STATIC_AUTH_SECRET')?.trim();
    const meteredUser = this.configService.get<string>('METERED_TURN_USERNAME')?.trim();
    const meteredPass = this.configService.get<string>('METERED_TURN_PASSWORD')?.trim();
    const genericUser = this.configService.get<string>('TURN_USERNAME')?.trim();
    const genericPass = this.configService.get<string>('TURN_PASSWORD')?.trim();
    const domain =
      this.configService.get<string>('METERED_TURN_DOMAIN')?.trim() || 'global.relay.metered.ca';

    const ttlSeconds = Math.max(
      60,
      Number(this.configService.get<number>('TURN_TTL_SECONDS')) || DEFAULT_TTL_SECONDS,
    );

    const configuredTurnUrls = (this.configService.get<string>('TURN_SERVER_URL') || '')
      .split(',')
      .map((url) => url.trim())
      .filter((url) => /^turns?:/i.test(url));

    const configuredStunUrls = (
      this.configService.get<string>('STUN_SERVER') ||
      'stun:stun.l.google.com:19302,stun:stun1.l.google.com:19302,stun:stun.cloudflare.com:3478'
    )
      .split(',')
      .map((url) => url.trim())
      .filter((url) => /^stun:/i.test(url));

    // Always provide a robust STUN set — free, public, and helps direct P2P
    // on permissive NATs even when TURN is absent. TURN remains required for
    // symmetric / carrier-grade NAT (common on mobile data).
    const defaultStunPool = [
      'stun:stun.l.google.com:19302',
      'stun:stun1.l.google.com:19302',
      'stun:stun.relay.metered.ca:80',
      'stun:stun.cloudflare.com:3478',
    ];
    const iceServers: IceServerConfig[] = [
      {
        urls: [...new Set([...defaultStunPool, ...configuredStunUrls])],
      },
    ];

    const hasCoturnHmac = Boolean(staticAuthSecret);
    const hasMetered = Boolean(meteredUser && meteredPass);
    const hasGenericStatic = Boolean(genericUser && genericPass);

    if (!hasCoturnHmac && !hasMetered && !hasGenericStatic) {
      this.logger.warn(
        'ICE config: TURN credentials missing (set TURN_STATIC_AUTH_SECRET, METERED_TURN_USERNAME/PASSWORD, or TURN_USERNAME/PASSWORD) - serving STUN only',
      );
      return {
        iceServers,
        turnAvailable: false,
        ttlSeconds: 300,
        provider: 'stun-only',
      };
    }

    // Per-user hourly cap to prevent relay abuse & unbounded TURN costs.
    const callerKey = userId?.trim() || 'anonymous';
    if (!this.recordAndCheckQuota(callerKey)) {
      this.quotaBlocks++;
      this.logger.warn(
        `ICE config: hourly TURN credential quota exceeded for caller; degrading to STUN-only`,
      );
      return {
        iceServers,
        turnAvailable: false,
        ttlSeconds: 300,
        provider: 'stun-only',
        quotaExceeded: true,
      };
    }

    // 1. Self-hosted coturn RFC 5389 time-limited HMAC-SHA1 credentials
    if (hasCoturnHmac && staticAuthSecret) {
      const expiry = Math.floor(Date.now() / 1000) + ttlSeconds;
      const ephemeralUsername = `${expiry}:${callerKey}`;
      const ephemeralCredential = createHmac('sha1', staticAuthSecret)
        .update(ephemeralUsername)
        .digest('base64');

      const turnUrls =
        configuredTurnUrls.length > 0
          ? configuredTurnUrls
          : [
              `turn:${domain}:3478`,
              `turn:${domain}:3478?transport=tcp`,
              `turns:${domain}:5349?transport=tcp`,
            ];

      iceServers.push({
        urls: turnUrls,
        username: ephemeralUsername,
        credential: ephemeralCredential,
      });
      this.logger.log(
        `ICE config: coturn HMAC-SHA1 TURN enabled with ${turnUrls.length} relay URL(s)`,
      );
      return {
        iceServers,
        turnAvailable: true,
        ttlSeconds,
        provider: 'coturn-hmac',
      };
    }

    // 2. Metered TURN or 3. Generic static TURN
    const username = hasMetered ? meteredUser! : genericUser!;
    const password = hasMetered ? meteredPass! : genericPass!;
    const provider: 'metered' | 'static-turn' = hasMetered ? 'metered' : 'static-turn';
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
    this.logger.log(`ICE config: TURN (${provider}) enabled with ${turnUrls.length} relay URL(s)`);
    return {
      iceServers,
      turnAvailable: true,
      ttlSeconds,
      provider,
    };
  }

  /** Operational telemetry for admin health checks (never exposes secrets). */
  getUsageStats(): TurnUsageStats {
    const cutoff = Date.now() - ONE_HOUR_MS;
    let grantsLastHour = 0;
    for (const [key, timestamps] of this.userGrants.entries()) {
      const fresh = timestamps.filter((t) => t >= cutoff);
      if (fresh.length === 0) {
        this.userGrants.delete(key);
      } else {
        this.userGrants.set(key, fresh);
        grantsLastHour += fresh.length;
      }
    }

    const provider = this.detectConfiguredProvider();
    return {
      turnConfigured: provider !== 'stun-only',
      provider,
      grantsLastHour,
      totalGrants: this.totalGrants,
      quotaBlocks: this.quotaBlocks,
      maxCredentialsPerUserPerHour: this.maxCredentialsPerHour(),
    };
  }

  private detectConfiguredProvider(): 'coturn-hmac' | 'metered' | 'static-turn' | 'stun-only' {
    if (this.configService.get<string>('TURN_STATIC_AUTH_SECRET')?.trim()) return 'coturn-hmac';
    if (
      this.configService.get<string>('METERED_TURN_USERNAME')?.trim() &&
      this.configService.get<string>('METERED_TURN_PASSWORD')?.trim()
    ) {
      return 'metered';
    }
    if (
      this.configService.get<string>('TURN_USERNAME')?.trim() &&
      this.configService.get<string>('TURN_PASSWORD')?.trim()
    ) {
      return 'static-turn';
    }
    return 'stun-only';
  }

  private maxCredentialsPerHour(): number {
    return Math.max(
      1,
      Number(this.configService.get<number>('TURN_MAX_CREDENTIALS_PER_HOUR')) ||
        DEFAULT_MAX_CREDENTIALS_PER_HOUR,
    );
  }

  private recordAndCheckQuota(callerKey: string): boolean {
    const now = Date.now();
    const cutoff = now - ONE_HOUR_MS;
    const max = this.maxCredentialsPerHour();
    const history = (this.userGrants.get(callerKey) || []).filter((t) => t >= cutoff);

    if (history.length >= max) {
      this.userGrants.set(callerKey, history);
      return false;
    }

    history.push(now);
    this.userGrants.set(callerKey, history);
    this.totalGrants++;
    return true;
  }
}
