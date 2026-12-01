/**
 * Static-import bisection probe: imports the FULL Nest application module
 * (the entire dependency graph, exactly as api/index does) and answers
 * with timing. SILENCE = something inside the graph hangs the isolate.
 */
import { AppModule } from '../../src/app.module';

export default function handler(_req: any, res: any) {
  res.statusCode = 200;
  res.setHeader('content-type', 'application/json');
  res.end(
    JSON.stringify({
      probe: 'appmodule',
      ok: true,
      module: AppModule.name,
      time: new Date().toISOString(),
    }),
  );
}
