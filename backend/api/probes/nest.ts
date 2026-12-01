/**
 * Static-import bisection probe: imports "@nestjs/core" exactly like the real boot
 * does (trace-safe static import) and answers with timing. SILENCE = this
 * package (or its load) is what kills the big function on the runtime.
 */
import * as payload from '@nestjs/core';

export default function handler(_req: any, res: any) {
  res.statusCode = 200;
  res.setHeader('content-type', 'application/json');
  res.end(JSON.stringify({ probe: 'nest', ok: true, keys: typeof payload, time: new Date().toISOString() }));
}
