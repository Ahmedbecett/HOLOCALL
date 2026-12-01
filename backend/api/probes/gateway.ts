/**
 * Direct-invocation probe of the production gateway file (no /api/v1
 * rewrite in the path): proves api/gateway.ts itself boots and answers.
 */
import gateway from '../gateway';

export default async function handler(req: any, res: any) {
  return gateway(req, res);
}
