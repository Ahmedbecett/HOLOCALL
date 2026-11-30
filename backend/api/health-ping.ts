/**
 * BISECTION PROBE - pure Node handler, ZERO dependencies.
 *
 * If /api/ping responds while /api/v1/health does not, the failure is in
 * the Nest bundle/runtime; if both fail, it is platform-level. This
 * isolates the cause in a single deploy without any guessing.
 */
export default function handler(_req: any, res: any) {
  res.statusCode = 200;
  res.setHeader('content-type', 'application/json');
  res.end(
    JSON.stringify({
      ok: true,
      service: 'holocall-ping',
      time: new Date().toISOString(),
    }),
  );
}
