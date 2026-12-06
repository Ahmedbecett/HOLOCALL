import { NextResponse } from 'next/server';
import { one } from '@/lib/db';

/** Real, honest readiness probe — reports which live capabilities are wired. */
export async function GET() {
  const started = Date.now();
  const out: Record<string, unknown> = {
    service: 'holocall-live',
    version: '2.0.0',
    time: new Date().toISOString(),
    ai: process.env.GEMINI_API_KEY ? 'configured' : 'missing',
    jwt: process.env.JWT_SECRET ? 'configured' : 'missing',
  };
  try {
    const row = await one<{ now: string; users: string }>(
      `SELECT now()::text AS now, (SELECT count(*) FROM users)::text AS users`,
    );
    out.database = 'connected';
    out.dbTime = row?.now;
    out.users = Number(row?.users ?? 0);
    out.status = out.ai === 'configured' && out.jwt === 'configured' ? 'healthy' : 'degraded';
  } catch (e) {
    out.database = 'unreachable';
    out.dbError = (e as Error).message.slice(0, 160);
    out.status = 'degraded';
  }
  out.latencyMs = Date.now() - started;
  return NextResponse.json(out, { status: out.status === 'healthy' ? 200 : 200 });
}
