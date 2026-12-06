import { NextResponse } from 'next/server';
import { jwtVerify, SignJWT } from 'jose';

/**
 * Shared server helpers for the HOLOCALL Live API.
 *
 * Auth is real JWT (access 15m / refresh 30d), signed with the same
 * JWT_SECRET / JWT_REFRESH_SECRET names the Nest backend uses, so a token
 * minted here is valid for the Android app and the Socket.IO signaling
 * namespace too. Passwords use Argon2id like the backend.
 */

export const ACCESS_TTL = '15m';
export const REFRESH_TTL = '30d';
export const RING_TTL_SECONDS = 45;
export const CONNECTED_TTL_MINUTES = 120;

export type Session = { id: string; username: string; displayName: string };

function secret(name: 'JWT_SECRET' | 'JWT_REFRESH_SECRET'): Uint8Array {
  const value = process.env[name] || (name === 'JWT_SECRET' ? process.env.JWT_SECRET : undefined);
  if (!value || value.length < 16) {
    throw Object.assign(new Error(`${name} is not configured`), { code: 'NO_SECRET' });
  }
  return new TextEncoder().encode(value);
}

export async function signTokens(user: Session) {
  const access = await new SignJWT({ id: user.id, username: user.username, type: 'access' })
    .setProtectedHeader({ alg: 'HS256' })
    .setIssuedAt()
    .setIssuer('holocall')
    .setAudience('holocall-app')
    .setExpirationTime(ACCESS_TTL)
    .sign(secret('JWT_SECRET'));
  const refresh = await new SignJWT({ id: user.id, type: 'refresh' })
    .setProtectedHeader({ alg: 'HS256' })
    .setIssuedAt()
    .setIssuer('holocall')
    .setAudience('holocall-app')
    .setExpirationTime(REFRESH_TTL)
    .sign(secret('JWT_REFRESH_SECRET'));
  return { accessToken: access, refreshToken: refresh, tokenType: 'Bearer', expiresIn: 900 };
}

export function bearer(req: Request): string | null {
  const header = req.headers.get('authorization') || '';
  const m = header.match(/^Bearer\s+(.+)$/i);
  return m ? m[1] : null;
}

export async function readSession(req: Request): Promise<Session | null> {
  const token = bearer(req);
  if (!token) return null;
  try {
    const { payload } = await jwtVerify(token, secret('JWT_SECRET'), {
      issuer: 'holocall',
      audience: 'holocall-app',
    });
    if (payload.type !== 'access' || !payload.id) return null;
    return {
      id: String(payload.id),
      username: String(payload.username || ''),
      displayName: String(payload.displayName || ''),
    };
  } catch {
    return null;
  }
}

export async function verifyRefresh(token: string) {
  try {
    const { payload } = await jwtVerify(token, secret('JWT_REFRESH_SECRET'), {
      issuer: 'holocall',
      audience: 'holocall-app',
    });
    if (payload.type !== 'refresh' || !payload.id) return null;
    return String(payload.id);
  } catch {
    return null;
  }
}

/** Authentication guard that also normalises every failure to one JSON shape. */
export async function requireSession(
  req: Request,
): Promise<{ session: Session } | { response: NextResponse }> {
  const session = await readSession(req);
  if (!session) {
    return {
      response: NextResponse.json(
        { error: { code: 'UNAUTHORIZED', message: 'الجلسة منتهية — سجّل الدخول من جديد' } },
        { status: 401 },
      ),
    };
  }
  return { session };
}

export class ApiError extends Error {
  status: number;
  code: string;
  constructor(status: number, code: string, message: string) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

export function fail(error: unknown) {
  if (error instanceof ApiError) {
    return NextResponse.json({ error: { code: error.code, message: error.message } }, {
      status: error.status,
    });
  }
  const e = error as { code?: string; message?: string; constraint?: string };
  const msg = e?.message || 'خطأ غير متوقع';
  if (e?.code === 'NO_SECRET') {
    return NextResponse.json(
      { error: { code: 'SERVER_MISCONFIGURED', message: 'مفتاح الأمان غير مهيّأ على الخادم' } },
      { status: 500 },
    );
  }
  if (e?.code === 'ECONNREFUSED' || e?.code === 'ENOTFOUND' || e?.code === 'ETIMEDOUT') {
    return NextResponse.json(
      { error: { code: 'DB_UNREACHABLE', message: 'قاعدة البيانات غير متاحة الآن' } },
      { status: 503 },
    );
  }
  if (e?.constraint?.includes('users_email_key')) {
    return NextResponse.json(
      { error: { code: 'EMAIL_TAKEN', message: 'هذا البريد مسجّل مسبقًا' } },
      { status: 409 },
    );
  }
  if (e?.constraint?.includes('users_username_key')) {
    return NextResponse.json(
      { error: { code: 'USERNAME_TAKEN', message: 'اسم المستخدم محجوز' } },
      { status: 409 },
    );
  }
  console.error('[api]', msg);
  return NextResponse.json(
    { error: { code: 'INTERNAL', message: 'حدث خطأ في الخادم — أعد المحاولة' } },
    { status: 500 },
  );
}

export async function body<T>(req: Request): Promise<T> {
  try {
    return (await req.json()) as T;
  } catch {
    throw new ApiError(400, 'BAD_BODY', 'صيغة الطلب غير صحيحة');
  }
}

export const publicUser = (row: {
  id: string;
  username: string;
  display_name?: string | null;
  displayName?: string | null;
  account_status?: string;
}) => ({
  id: row.id,
  username: row.username,
  displayName: row.display_name ?? row.displayName ?? row.username,
});
