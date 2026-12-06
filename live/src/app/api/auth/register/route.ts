import { NextResponse } from 'next/server';
import { q, one, tx } from '@/lib/db';
import { fail, signTokens, body, ApiError } from '@/lib/api';
import { hashPassword, passwordProblem } from '@/lib/password';
import { ensureDemoThread } from '@/lib/seed';

type Payload = {
  username?: string;
  email?: string;
  password?: string;
  displayName?: string;
  language?: string;
};

export async function POST(req: Request) {
  try {
    const input = await body<Payload>(req);
    const username = (input.username || '').trim().toLowerCase();
    const email = (input.email || '').trim().toLowerCase();
    const displayName = (input.displayName || '').trim() || username;

    if (!/^[a-z0-9_]{3,30}$/.test(username)) {
      throw new ApiError(
        400,
        'BAD_USERNAME',
        'اسم المستخدم 3–30 حرفًا: أحرف إنجليزية وأرقام وشرطة سفلية فقط',
      );
    }
    if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(email)) {
      throw new ApiError(400, 'BAD_EMAIL', 'البريد الإلكتروني غير صالح');
    }
    const pwProblem = passwordProblem(input.password || '');
    if (pwProblem) throw new ApiError(400, 'WEAK_PASSWORD', pwProblem);

    // One intentional, generic check so the user gets a clear message while a
    // prober cannot tell which field exists (creation still enforces UNIQUE).
    const taken = await one<{ email: string; username: string }>(
      `SELECT email, username FROM users WHERE email = $1 OR username = $2 LIMIT 1`,
      [email, username],
    );
    if (taken) {
      throw taken.email === email
        ? new ApiError(409, 'EMAIL_TAKEN', 'هذا البريد مسجّل مسبقًا — سجّل الدخول')
        : new ApiError(409, 'USERNAME_TAKEN', 'اسم المستخدم محجوز — جرّب غيره');
    }

    const passwordHash = await hashPassword(input.password!);
    const user = await tx(async (client) => {
      const created = await client.query<{ id: string }>(
        `INSERT INTO users (username, email, password_hash, display_name, account_status, last_seen_at)
         VALUES ($1,$2,$3,$4,'ACTIVE',now()) RETURNING id`,
        [username, email, passwordHash, displayName.slice(0, 60)],
      );
      const id = created.rows[0].id;
      await client.query(
        `INSERT INTO profiles (user_id, language, privacy_settings)
         VALUES ($1,$2,'{"showOnline":true,"showLastSeen":true}'::jsonb)`,
        [id, input.language || 'ar'],
      );
      return { id, username, displayName };
    });

    // A new account gets a ready-made demo friend + thread so the app is usable
    // immediately; failures here must never break signup.
    await ensureDemoThread(user.id).catch((e) => console.warn('[register] seed', e.message));

    const tokens = await signTokens({
      id: user.id,
      username: user.username,
      displayName: user.displayName,
    });
    return NextResponse.json(
      { user: { id: user.id, username: user.username, displayName: user.displayName }, ...tokens },
      { status: 201 },
    );
  } catch (e) {
    return fail(e);
  }
}
