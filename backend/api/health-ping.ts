/**
 * BISECTION PROBE - pure Node handler, ZERO dependencies.
 *
 * If /api/ping responds while /api/v1/health does not, the failure is in
 * the Nest bundle/runtime; if both fail, it is platform-level. This
 * isolates the cause in a single deploy without any guessing.
 *
 * The body carries the deploying commit SHA so CI smoke runs can WAIT for
 * the deployment carrying the code under test before probing (no more
 * stale-deployment ambiguity).
 */
export default function handler(_req: any, res: any) {
  res.statusCode = 200;
  res.setHeader('content-type', 'application/json');
  res.end(
    JSON.stringify({
      ok: true,
      service: 'holocall-ping',
      time: new Date().toISOString(),
      commit: process.env.VERCEL_GIT_COMMIT_SHA || null,
      probeVersion: 3,
    }),
  );
}
