import { NextResponse } from 'next/server';
import { one, q } from '@/lib/db';
import { fail, signTokens, body, ApiError } from '@/lib/api';
import { verifyPassword } from '@/lib/password';
import { ensureDemoThread } from '@/lib/seed';

export async function POST(req: Request) {
  try {
    const input = await body<{ email?: string; password?: string }>(req);
    const email = (input.email || '').trim().toLowerCase();
    const password = input.password || '';
    if (!email || !password) throw new ApiError(400, 'MISSING_FIELDS', 'أدخل البريد وكلمة المرور');

    const user = await one<{
      id: string;
      username: string;
      display_name: string | null;
      password_hash: string;
      account_status: string;
    }>(
      `SELECT id, username, display_name, password_hash, account_status FROM users WHERE lower(email) = $1`,
      [email],
    );

    // Constant-ish answer for both "no account" and "wrong password".
    const valid = user ? await verifyPassword(user.password_hash, password) : false;
    if (!user || !valid) {
      throw new ApiError(401, 'BAD_CREDENTIALS', 'البريد أو كلمة المرور غير صحيحة');
    }
    if (user.account_status !== 'ACTIVE') {
      throw new ApiError(403, 'ACCOUNT_INACTIVE', 'هذا الحساب موقوف أو محذوف');
    }

    await q(`UPDATE users SET last_seen_at = now() WHERE id = $1`, [user.id]).catch(() => undefined);
    await ensureDemoThread(user.id).catch((e) => console.warn('[login] seed', e.message));

    const tokens = await signTokens({
      id: user.id,
      username: user.username,
      displayName: user.display_name || user.username,
    });
    return NextResponse.json({
      user: {
        id: user.id,
        username: user.username,
        displayName: user.display_name || user.username,
      },
      ...tokens,
    });
  } catch (e) {
    return fail(e);
  }
}
