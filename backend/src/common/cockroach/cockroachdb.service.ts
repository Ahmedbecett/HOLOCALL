import { Injectable, Logger, OnModuleDestroy } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { Pool } from 'pg';

export type CockroachHealth = 'up' | 'down' | 'unconfigured';

/**
 * CockroachDB standby connection (optional, Postgres-compatible wire).
 *
 * Rules honored by this service:
 *  - Neon (DATABASE_URL) remains the PRIMARY datastore; nothing here is
 *    used for app reads/writes. This is a standby/readiness integration.
 *  - Credentials come exclusively from COCKROACHDB_URL in the server
 *    environment — never from code or files.
 *  - All operations are lazy + bounded (3s connect / 2s query) so the
 *    main API can never hang on this optional dependency.
 */
@Injectable()
export class CockroachdbService implements OnModuleDestroy {
  private readonly logger = new Logger(CockroachdbService.name);
  private pool: Pool | null = null;

  constructor(private readonly configService: ConfigService) {}

  get configured(): boolean {
    return Boolean(this.configService.get<string>('COCKROACHDB_URL'));
  }

  private getPool(): Pool {
    if (!this.pool) {
      this.pool = new Pool({
        connectionString: this.configService.get<string>('COCKROACHDB_URL'),
        max: 2,
        connectionTimeoutMillis: 3000,
        statement_timeout: 2000,
        ssl: { rejectUnauthorized: false }, // CRDB serverless requires TLS
      });
      this.pool.on('error', (err) => {
        this.logger.warn(`CRDB pool error: ${err.message}`);
      });
    }
    return this.pool;
  }

  /** SELECT 1 health probe — safe, read-only, bounded. */
  async ping(): Promise<{
    status: CockroachHealth;
    latencyMs?: number;
    version?: string;
    error?: string;
  }> {
    if (!this.configured) {
      return { status: 'unconfigured' };
    }
    const started = Date.now();
    try {
      const res = await this.getPool().query('SELECT version() AS v');
      return {
        status: 'up',
        latencyMs: Date.now() - started,
        version: String(res.rows?.[0]?.v ?? '').split(' ')[0] || 'cockroachdb',
      };
    } catch (e) {
      const message = e instanceof Error ? e.message : String(e);
      this.logger.warn(`CRDB ping failed: ${message.slice(0, 160)}`);
      return { status: 'down', error: message.slice(0, 200) };
    }
  }

  async onModuleDestroy() {
    if (this.pool) {
      await this.pool.end().catch(() => undefined);
      this.pool = null;
    }
  }
}
