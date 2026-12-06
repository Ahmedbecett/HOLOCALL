import { Controller, Get } from '@nestjs/common';
import { ApiTags, ApiOperation } from '@nestjs/swagger';
import { Public } from '../common/decorators/public.decorator';
import { PrismaService } from '../common/prisma/prisma.service';
import { CockroachdbService } from '../common/cockroach/cockroachdb.service';
import { AppwriteService } from '../appwrite/appwrite.service';
import { GeminiService } from '../ai/gemini.service';
import { AuthService } from '../auth/auth.service';
import { FcmService } from '../notifications/fcm.service';

@ApiTags('health')
@Controller('health')
export class HealthController {
  constructor(
    private readonly prisma: PrismaService,
    private readonly cockroachdb: CockroachdbService,
    private readonly appwrite: AppwriteService,
    private readonly gemini: GeminiService,
    private readonly auth: AuthService,
    private readonly fcm: FcmService,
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

  /**
   * FCM / push diagnostics (public, no secrets): shows whether the deployed
   * server can send pushes (ADC on Cloud Run, skipped on Render without WIF),
   * which project/credential source is in use, and a permission probe without
   * sending to a real device.
   */
  @Get('fcm')
  @Public()
  @ApiOperation({ summary: 'FCM push diagnostics (no secret, permission probe)' })
  async fcmProbe() {
    // Bounded probe — fail-fast within ~2s on network/IAM issues
    const probe = await Promise.race([
      this.fcm.probePermissions(),
      new Promise<null>((resolve) => setTimeout(() => resolve(null), 2000)),
    ]).catch(() => null);

    if (!probe) {
      const d = this.fcm.getDiagnostics();
      return {
        timestamp: new Date().toISOString(),
        ...d,
        permissionCheck: 'timeout (IAM or metadata server did not respond in 2s)',
        canAttemptSend: false,
        hint: d.enabled
          ? 'FCM initialized but permission probe timed out — check logs and IAM (00-prepare-iam.sh).'
          : 'FCM not initialized (expected on Render without WIF; polling fallback active).',
      };
    }
    return { timestamp: new Date().toISOString(), ...probe };
  }

  @Get()
  @Public()
  @ApiOperation({ summary: 'Health check endpoint' })
  async healthCheck() {
    const dbHealth = await this.checkDatabase();
    let schemaOk = false;
    let schemaDriftSummary: string | null = null;
    let schemaHash: string | null = null;

    if (dbHealth) {
      const sync = await Promise.race([
        this.prisma.ensureSchemaSynced(false),
        new Promise<null>((resolve) => setTimeout(() => resolve(null), 5_000)),
      ]).catch(() => null);
      if (sync) {
        schemaOk = sync.synced;
        schemaHash = sync.schemaHash;
        if (!sync.synced) {
          const missing = [
            ...sync.parityAfter.missingTables,
            ...sync.parityAfter.missingColumns,
            ...sync.parityAfter.missingEnums,
            ...sync.parityAfter.missingEnumValues,
          ];
          schemaDriftSummary =
            missing.length > 0
              ? `SCHEMA_DRIFT: ${missing.slice(0, 8).join(', ')}`
              : sync.parityAfter.error || 'SCHEMA_SYNC_INCOMPLETE';
        }
      } else {
        const cached = this.prisma.getLastSchemaParity();
        schemaOk = Boolean(cached?.ok);
        schemaHash = cached?.schemaHash ?? null;
        if (!schemaOk) {
          schemaDriftSummary = 'SCHEMA_CHECK_TIMEOUT';
        }
      }
    }

    const fullyHealthy = dbHealth && schemaOk;

    return {
      status: fullyHealthy ? 'healthy' : 'degraded',
      timestamp: new Date().toISOString(),
      services: {
        database: !dbHealth ? 'down' : schemaOk ? 'up' : 'schema_drift',
        databaseError: !dbHealth ? this.prisma.dbError() : schemaDriftSummary,
        schemaHash,
        redis: process.env.REDIS_HOST ? 'configured' : 'not_configured',
        // CockroachDB standby (optional; bounded probe, never blocks the API)
        cockroachdb: (await this.cockroachdb.ping()).status,
        // Appwrite central platform (optional; bounded probe)
        appwrite: (await this.appwrite.ping()).status,
        // Boolean only — never the key itself. Lets ops see instantly whether
        // the AI features have a credential at runtime.
        ai: process.env.GEMINI_API_KEY ? 'configured' : 'not_configured',
        aiModel: this.gemini.modelName,
        fcm: this.fcm.getDiagnostics(),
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
