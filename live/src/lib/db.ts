import { Pool, type PoolConfig } from 'pg';

/**
 * One process-wide Postgres pool for the whole app.
 *
 * The app talks to the same PostgreSQL database the Nest backend uses
 * (Supabase / Neon / local), with exactly the same schema: users, profiles,
 * avatars, friendships, conversations, messages, calls, devices, moments,
 * notifier rows. Every read/write below therefore stays 1:1 compatible with
 * the Android client — nothing is mocked and nothing is duplicated.
 */

let pool: Pool | null = null;

function connectionString(): string {
  const raw =
    process.env.DATABASE_URL ||
    process.env.POSTGRES_URL ||
    process.env.NEON_DATABASE_URL ||
    '';
  if (!raw) {
    throw new Error(
      'DATABASE_URL is not set. Point it at the HOLOCALL Postgres (Supabase/Neon) database.',
    );
  }
  // Prisma-style URLs may carry ?schema=public&sslmode=require — pg accepts the
  // rest, and Supabase/Neon require TLS unless the URL says otherwise.
  return raw;
}

export function isDbConfigured(): boolean {
  return Boolean(
    process.env.DATABASE_URL || process.env.POSTGRES_URL || process.env.NEON_DATABASE_URL,
  );
}

export function getPool(): Pool {
  if (pool) return pool;
  const config: PoolConfig = {
    connectionString: connectionString(),
    max: Number(process.env.PGPOOL_MAX || 5),
    idleTimeoutMillis: 20_000,
    connectionTimeoutMillis: 12_000,
  };
  // Hosted Postgres (Supabase/Neon) needs TLS; a local/socket URL does not —
  // sending SSL over a unix socket fails with "server does not support SSL".
  const url = String(config.connectionString);
  const local = /host=\/|localhost|127\.0\.0\.1/.test(url);
  if (!local && !/sslmode=disable/.test(url)) {
    config.ssl = { rejectUnauthorized: false };
  }
  pool = new Pool(config);
  pool.on('error', (err) => {
    // A dead idle socket must never take the process down; the pool replaces it.
    console.error('[db] idle client error:', err.message);
  });
  return pool;
}

export async function q<T = Record<string, unknown>>(
  sql: string,
  params: unknown[] = [],
): Promise<T[]> {
  const res = await getPool().query(sql, params as never[]);
  return res.rows as T[];
}

export async function one<T = Record<string, unknown>>(
  sql: string,
  params: unknown[] = [],
): Promise<T | null> {
  const rows = await q<T>(sql, params);
  return rows[0] ?? null;
}

/** Run several statements as one transaction. */
export async function tx<T>(fn: (client: import('pg').PoolClient) => Promise<T>): Promise<T> {
  const client = await getPool().connect();
  try {
    await client.query('BEGIN');
    const out = await fn(client);
    await client.query('COMMIT');
    return out;
  } catch (e) {
    try {
      await client.query('ROLLBACK');
    } catch {
      /* connection already gone */
    }
    throw e;
  } finally {
    client.release();
  }
}
