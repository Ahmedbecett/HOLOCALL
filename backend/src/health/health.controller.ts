import { Controller, Get } from '@nestjs/common';
import { ApiTags, ApiOperation } from '@nestjs/swagger';
import { Public } from '../common/decorators/public.decorator';
import { PrismaService } from '../common/prisma/prisma.service';
import { CockroachdbService } from '../common/cockroach/cockroachdb.service';
import { AppwriteService } from '../appwrite/appwrite.service';
import { GeminiService } from '../ai/gemini.service';
import { AuthService } from '../auth/auth.service';

@ApiTags('health')
@Controller('health')
export class HealthController {
  constructor(
    private readonly prisma: PrismaService,
    private readonly cockroachdb: CockroachdbService,
    private readonly appwrite: AppwriteService,
    private readonly gemini: GeminiService,
    private readonly auth: AuthService,
  ) {}

  @Get('time')
  @Public()
  @ApiOperation({ summary: 'Server UTC time (sync anchor for offline catch-up + timezones)' })
  serverTime() {
    const now = new Date();
    return { utc: now.toISOString(), epochMs: now.getTime(), timezone: 'UTC' };
  }

  /**
   * AI provider diagnostics (public, no secrets): proves whether the deployed
   * server can actually reach Gemini, and with which status. This is how a
   * user-visible 503 gets traced to its real cause.
   */
  @Get('ai')
  @Public()
  @ApiOperation({ summary: 'Live AI provider probe (status only, never the key)' })
  async aiProbe() {
    const probe = await this.gemini.probe();
    return { timestamp: new Date().toISOString(), ...probe };
  }

  /**
   * Session-chain diagnostics (public, no secrets): proves the deployed server
   * can sign AND verify both token types. If this is green while users still
   * get "session expired", the cause is a rotated secret invalidating older
   * refresh tokens — not a broken endpoint.
   */
  @Get('auth')
  @Public()
  @ApiOperation({ summary: 'JWT sign/verify self-check (booleans only)' })
  async authProbe() {
    return { timestamp: new Date().toISOString(), ...(await this.auth.checkTokenSecrets()) };
  }

  @Get()
  @Public()
  @ApiOperation({ summary: 'Health check endpoint' })
  async healthCheck() {
    const dbHealth = await this.checkDatabase();

    return {
      status: dbHealth ? 'healthy' : 'degraded',
      timestamp: new Date().toISOString(),
      services: {
        database: dbHealth ? 'up' : 'down',
        databaseError: dbHealth ? null : this.prisma.dbError(),
        redis: process.env.REDIS_HOST ? 'configured' : 'not_configured',
        // CockroachDB standby (optional; bounded probe, never blocks the API)
        cockroachdb: (await this.cockroachdb.ping()).status,
        // Appwrite central platform (optional; bounded probe)
        appwrite: (await this.appwrite.ping()).status,
        // Boolean only — never the key itself. Lets ops see instantly whether
        // the AI features have a credential at runtime.
        ai: process.env.GEMINI_API_KEY ? 'configured' : 'not_configured',
        aiModel: process.env.GEMINI_MODEL || 'gemini-2.0-flash',
      },
      version: '1.3.1',
    };
  }

  /**
   * Guarded probe: a hung database (TCP blackhole to a dead/suspended
   * provider) must degrade /health to an honest `degraded` answer within
   * 5s — never hang the endpoint itself. No hosts or credentials in the
   * response.
   */
  private async checkDatabase(): Promise<boolean> {
    try {
      await Promise.race([
        this.prisma.$queryRaw`SELECT 1`,
        new Promise<never>((_, reject) =>
          setTimeout(() => reject(new Error('DB_PING_TIMEOUT')), 5_000),
        ),
      ]);
      return true;
    } catch {
      return false;
    }
  }
}
