/**
 * Static-import bisection probe: imports @prisma/client AND constructs a
 * PrismaClient (this loads the native query engine — the classic silent
 * killer on serverless runtimes). SILENCE = the engine is what kills the
 * big function.
 */
import { PrismaClient } from '@prisma/client';

export default async function handler(_req: any, res: any) {
  const started = Date.now();
  const client = new PrismaClient();
  res.statusCode = 200;
  res.setHeader('content-type', 'application/json');
  res.end(
    JSON.stringify({
      probe: 'prisma',
      ok: true,
      engineLoadedMs: Date.now() - started,
      time: new Date().toISOString(),
      dsnless: true,
      _client: client !== null,
    }),
  );
}
