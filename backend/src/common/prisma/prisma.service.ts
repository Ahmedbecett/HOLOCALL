import { Injectable, OnModuleDestroy, OnModuleInit, Logger } from '@nestjs/common';
import { PrismaClient } from '@prisma/client';

/**
 * Serverless-safe Prisma lifecycle.
 *
 * The classic `await this.$connect()` inside onModuleInit KILLS a serverless
 * function when the database is unreachable: the connect can hang far beyond
 * any request timeout (TCP blackhole), the function never boots, and every
 * route — including /health — returns 0 bytes until the platform gives up.
 * That was the "login does nothing, server silent" incident.
 *
 * Contract here (NEVER block boot, NEVER crash the lambda):
 *  - boot races $connect against a 10s guard; whatever the outcome the Nest
 *    application context still comes up and serves;
 *  - if the connect settles later (e.g. a suspended Neon compute woke up)
 *    the flag flips to healthy for subsequent warm requests;
 *  - the health endpoint reports honest state via isDbHealthy() with only a
 *    COARSE error class (never the URL, host or credentials).
 */
@Injectable()
export class PrismaService extends PrismaClient implements OnModuleInit, OnModuleDestroy {
  private readonly logger = new Logger(PrismaService.name);

  private dbHealthy = false;
  private dbErrorClass: string | null = null;

  constructor() {
    super({
      log: [
        { emit: 'stdout', level: 'info' },
        { emit: 'stdout', level: 'warn' },
        { emit: 'stdout', level: 'error' },
      ],
    });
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

    const connect = this.$connect()
      .then(() => {
        this.dbHealthy = true;
        this.dbErrorClass = null;
        this.logger.log('Database connection established');
      })
      .catch((error) => {
        // Coarse class only — never leak hosts or credentials.
        this.dbErrorClass =
          (error as { code?: string; errorCode?: string })?.code ||
          (error as { errorCode?: string })?.errorCode ||
          'DB_ERROR';
        this.logger.warn(
          `Database not reachable at boot (${this.dbErrorClass}) — serving degraded`,
        );
      });

    await Promise.race([Promise.all([connect, settled]).then(() => undefined), guard]);
  }

  /** Live health: rechecked lazily by the health endpoint via ping(). */
  isDbHealthy(): boolean {
    return this.dbHealthy;
  }

  dbError(): string | null {
    return this.dbErrorClass;
  }

  async onModuleDestroy(): Promise<void> {
    await this.$disconnect();
  }
}
