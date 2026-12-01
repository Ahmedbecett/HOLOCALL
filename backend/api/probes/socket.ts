/**
 * Static-import bisection probe: imports "socket.io" exactly like the real boot
 * does (trace-safe static import) and answers with timing. SILENCE = this
 * package (or its load) is what kills the big function on the runtime.
 */
import * as payload from 'socket.io';

export default function handler(_req: any, res: any) {
  res.statusCode = 200;
  res.setHeader('content-type', 'application/json');
  res.end(JSON.stringify({ probe: 'socket', ok: true, keys: typeof payload, time: new Date().toISOString() }));
}
