/**
 * Direct-invocation probe of the production gateway file (no /api/v1
 * rewrite in the path): proves api/gateway.ts itself boots and answers.
 */
export { default, default as handler } from '../gateway';
