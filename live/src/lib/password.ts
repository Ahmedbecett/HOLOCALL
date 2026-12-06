import { argon2id, argon2Verify } from 'hash-wasm';

/**
 * Argon2id password hashing (same algorithm the Nest backend uses), in pure
 * WASM so the web app runs on any host without a native build step.
 * Memory 19 MiB / 2 passes / 1 lane — the OWASP baseline.
 */
const OPTS = { parallelism: 1, iterations: 2, memorySize: 19456, hashLength: 32 } as const;

export async function hashPassword(password: string): Promise<string> {
  const salt = new Uint8Array(16);
  crypto.getRandomValues(salt);
  return argon2id({ password, salt, ...OPTS, outputType: 'encoded' });
}

export async function verifyPassword(hash: string, password: string): Promise<boolean> {
  if (!hash || !hash.startsWith('$argon2')) return false;
  try {
    return await argon2Verify({ password, hash });
  } catch {
    return false;
  }
}

export function passwordProblem(password: string): string | null {
  if (typeof password !== 'string' || password.length < 8) {
    return 'كلمة المرور يجب أن تكون 8 أحرف على الأقل';
  }
  if (password.length > 128) return 'كلمة المرور طويلة جدًا';
  if (!/[a-z]/.test(password) || !/[A-Z]/.test(password) || !/\d/.test(password)) {
    return 'كلمة المرور تحتاج حرفًا كبيرًا وحرفًا صغيرًا ورقمًا';
  }
  return null;
}
