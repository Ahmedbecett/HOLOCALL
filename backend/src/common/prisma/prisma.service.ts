import { Injectable, OnModuleDestroy, OnModuleInit, Logger } from '@nestjs/common';
import { PrismaClient } from '@prisma/client';
import { SchemaParityReport, SchemaSyncResult, SchemaSyncRunner } from './schema-sync';

const TRANSIENT_PRISMA_CODES = new Set(['P1001', 'P1002', 'P1008', 'P1017', 'P2024']);
const SCHEMA_DRIFT_PRISMA_CODES = new Set(['P2021', 'P2022']);

function isTransientDbError(error: unknown): boolean {
  const err = error as { code?: string; errorCode?: string; message?: string } | null;
  if (!err) return false;
  if (err.code && TRANSIENT_PRISMA_CODES.has(err.code)) return true;
  if (err.errorCode && TRANSIENT_PRISMA_CODES.has(err.errorCode)) return true;
  const msg = String(err.message || '');
  return (
    /Server has closed the connection/i.test(msg) ||
    /Can't reach database server/i.test(msg) ||
    /Connection terminated unexpectedly/i.test(msg) ||
    /Connection reset by peer/i.test(msg) ||
    /Timed out fetching a new connection/i.test(msg) ||
    /ECONNRESET|ETIMEDOUT|EPIPE/i.test(msg)
  );
}

function isSchemaDriftError(error: unknown): boolean {
  const err = error as { code?: string; errorCode?: string; message?: string } | null;
  if (!err) return false;
  if (err.code && SCHEMA_DRIFT_PRISMA_CODES.has(err.code)) return true;
  if (err.errorCode && SCHEMA_DRIFT_PRISMA_CODES.has(err.errorCode)) return true;
  const msg = String(err.message || '');
  return /does not exist in the current database/i.test(msg);
}

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

/**
 * Serverless-safe, self-healing Prisma lifecycle.
 *
 * Contract (NEVER block boot, NEVER crash the lambda, NEVER leave schema drift
 * or Neon cold-wake disconnects as user-facing HTTP 500s):
 *  - Boot races `$connect()` + additive schema parity check against an 8s guard
 *    so the Nest application context always comes up and serves.
 *  - On any Prisma `P2021`/`P2022` (missing table/column after a schema update),
 *    runs strictly-additive idempotent sync ONCE and transparently retries the
 *    query.
 *  - On transient serverless DB disconnects (`P1001`, `P1017`, Neon auto-suspend
 *    wake-up), reconnects and retries with bounded backoff so cold DB wakes are
 *    invisible to callers.
 */
@Injectable()
export class PrismaService extends PrismaClient implements OnModuleInit, OnModuleDestroy {
  private readonly logger = new Logger(PrismaService.name);
  private readonly schemaSync: SchemaSyncRunner;

  private dbHealthy = false;
  private dbErrorClass: string | null = null;
  private reconnectInFlight: Promise<void> | null = null;

  constructor() {
    super({
      log: [
        { emit: 'stdout', level: 'info' },
        { emit: 'stdout', level: 'warn' },
        { emit: 'stdout', level: 'error' },
      ],
    });

    this.schemaSync = new SchemaSyncRunner({
      $queryRawUnsafe: <T = unknown>(query: string, ...values: unknown[]): Promise<T> =>
        this.$queryRawUnsafe<T>(query, ...values),
      $executeRawUnsafe: (query: string, ...values: unknown[]): Promise<number> =>
        this.$executeRawUnsafe(query, ...values),
    });

    if (typeof this.$use === 'function') {
      this.$use(async (params: { model?: string; action: string }, next: (p: any) => Promise<any>) => {
        let healedSchema = false;
        let transientAttempts = 0;
        const maxTransientRetries = 2;

        while (true) {
          try {
            const result = await next(params);
            if (!this.dbHealthy) {
              this.dbHealthy = true;
              this.dbErrorClass = null;
            }
            return result;
          } catch (error) {
            // 1) Self-heal missing table/column (P2021 / P2022) once, then retry.
            if (!healedSchema && isSchemaDriftError(error)) {
              healedSchema = true;
              this.logger.warn(
                `Prisma schema drift on ${params.model ?? 'raw'}.${params.action} — running automatic additive schema sync`,
              );
              const sync = await this.schemaSync.ensureSynced(true);
              if (sync.synced) {
                continue;
              }
            }

            // 2) Recover transparently from Neon serverless auto-suspend / stale socket.
            if (transientAttempts < maxTransientRetries && isTransientDbError(error)) {
              transientAttempts += 1;
              const backoffMs = transientAttempts === 1 ? 400 : 1_200;
              this.logger.warn(
                `Transient DB error on ${params.model ?? 'raw'}.${params.action} (attempt ${transientAttempts}/${maxTransientRetries}) — reconnecting in ${backoffMs}ms`,
              );
              await sleep(backoffMs);
              await this.reconnectSafely();
              continue;
            }

            throw error;
          }
        }
      });
    }
  }

  private async reconnectSafely(): Promise<void> {
    if (this.reconnectInFlight) {
      return this.reconnectInFlight;
    }
    this.reconnectInFlight = (async () => {
      try {
        await this.$disconnect().catch(() => undefined);
        await this.$connect();
        this.dbHealthy = true;
        this.dbErrorClass = null;
      } catch (error) {
        this.dbHealthy = false;
        this.dbErrorClass =
          (error as { code?: string; errorCode?: string })?.code ||
          (error as { errorCode?: string })?.errorCode ||
          'DB_RECONNECT_ERROR';
      }
    })().finally(() => {
      this.reconnectInFlight = null;
    });
    return this.reconnectInFlight;
  }

  async onModuleInit(): Promise<void> {
    const CONNECT_GUARD_MS = 8_000;
    let settle: () => void;
    const settled = new Promise<void>((resolve) => (settle = resolve));
    const guard = new Promise<void>((_resolve) =>
      setTimeout(() => {
        if (!this.dbHealthy && !this.dbErrorClass) this.dbErrorClass = 'CONNECT_TIMEOUT';
        settle();
      }, CONNECT_GUARD_MS),
    );

    const connectAndSync = this.$connect()
      .then(async () => {
        this.dbHealthy = true;
        this.dbErrorClass = null;
        this.logger.log('Database connection established');
        const sync = await this.schemaSync.ensureSynced(false);
        if (!sync.synced) {
          this.logger.warn(
            `Boot schema sync incomplete: missingTables=${sync.parityAfter.missingTables.length} missingColumns=${sync.parityAfter.missingColumns.length}`,
          );
        }
      })
      .catch((error: unknown) => {
        // Coarse class only — never leak hosts or credentials.
        this.dbErrorClass =
          (error as { code?: string; errorCode?: string })?.code ||
          (error as { errorCode?: string })?.errorCode ||
          'DB_ERROR';
        this.logger.warn(
          `Database not reachable at boot (${this.dbErrorClass}) — serving degraded`,
        );
      })
      .finally(() => {
        settle();
      });

    await Promise.race([Promise.all([connectAndSync, settled]).then(() => undefined), guard]);
  }

  /** Live health: rechecked lazily by the health endpoint via ping(). */
  isDbHealthy(): boolean {
    return this.dbHealthy;
  }

  dbError(): string | null {
    return this.dbErrorClass;
  }

  checkSchemaParity(): Promise<SchemaParityReport> {
    return this.schemaSync.checkParity();
  }

  ensureSchemaSynced(force = false): Promise<SchemaSyncResult> {
    return this.schemaSync.ensureSynced(force);
  }

  getLastSchemaParity(): SchemaParityReport | null {
    return this.schemaSync.getLastParity();
  }

  async onModuleDestroy(): Promise<void> {
    await this.$disconnect();
  }
}
