import { NextResponse } from 'next/server';
import { one, q } from '@/lib/db';
import { fail, requireSession, body } from '@/lib/api';

export async function GET(req: Request) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;
    const { id } = auth.session;

    const user = await one<{
      id: string;
      username: string;
      display_name: string | null;
      email: string;
      bio: string | null;
      language: string | null;
      privacy_settings: Record<string, unknown> | null;
      avatar_status: string | null;
      created_at: string;
    }>(
      `SELECT u.id, u.username, u.display_name, u.email, u.created_at::text,
              p.bio, p.language, p.privacy_settings,
              a.processing_status AS avatar_status
       FROM users u
       LEFT JOIN profiles p ON p.user_id = u.id
       LEFT JOIN avatars a ON a.user_id = u.id
       WHERE u.id = $1`,
      [id],
    );

    const counts = await one<{ friends: string; unread: string; missed: string }>(
      `SELECT
        (SELECT count(*) FROM friendships f
          WHERE f.status='ACCEPTED' AND (f.requester_id=$1 OR f.receiver_id=$1))::text AS friends,
        (SELECT count(*) FROM messages m
          JOIN conversation_members cm ON cm.conversation_id = m.conversation_id AND cm.user_id = $1
          WHERE m.sender_id <> $1 AND m.read_at IS NULL AND m.deleted_at IS NULL)::text AS unread,
        (SELECT count(*) FROM calls c
          WHERE c.receiver_id = $1 AND c.status = 'MISSED')::text AS missed`,
      [id],
    );

    await q(`UPDATE users SET last_seen_at = now() WHERE id = $1`, [id]).catch(() => undefined);

    const privacy = (user?.privacy_settings ?? {}) as Record<string, unknown>;
    return NextResponse.json({
      user: {
        ...user,
        displayName: user?.display_name || user?.username,
        privacySettings: privacy,
        avatarStatus: user?.avatar_status,
      },
      counts: {
        friends: Number(counts?.friends ?? 0),
        unread: Number(counts?.unread ?? 0),
        missed: Number(counts?.missed ?? 0),
      },
    });
  } catch (e) {
    return fail(e);
  }
}

export async function PATCH(req: Request) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;
    const me = auth.session.id;
    const input = await body<{
      displayName?: string;
      bio?: string;
      language?: string;
      privacySettings?: Record<string, unknown>;
    }>(req);

    if (typeof input.displayName === 'string') {
      const name = input.displayName.trim().slice(0, 60);
      await q(`UPDATE users SET display_name = $1, updated_at = now() WHERE id = $2`, [name || null, me]);
    }

    const fields: string[] = [];
    const values: unknown[] = [me];
    if (typeof input.bio === 'string') {
      values.push(input.bio.slice(0, 300));
      fields.push(`bio = $${values.length}`);
    }
    if (typeof input.language === 'string') {
      values.push(input.language.slice(0, 8));
      fields.push(`language = $${values.length}`);
    }
    if (input.privacySettings && typeof input.privacySettings === 'object') {
      const current = await one<{ privacy_settings: Record<string, unknown> }>(
        `SELECT privacy_settings FROM profiles WHERE user_id = $1`,
        [me],
      );
      values.push(JSON.stringify({ ...(current?.privacy_settings ?? {}), ...input.privacySettings }));
      fields.push(`privacy_settings = $${values.length}::jsonb`);
    }
    if (fields.length) {
      await q(
        `INSERT INTO profiles (user_id) VALUES ($1)
         ON CONFLICT (user_id) DO UPDATE SET ${fields.join(', ')}, updated_at = now()`,
        values,
      );
    }
    return NextResponse.json({ ok: true });
  } catch (e) {
    return fail(e);
  }
}

/** Soft-delete: the row survives (message integrity) but the account is closed. */
export async function DELETE(req: Request) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;
    await q(
      `UPDATE users SET account_status='DELETED', deleted_at=now(),
        email = concat('deleted+', id, '@holocall.local'),
        username = concat('deleted_', left(replace(id::text,'-',''), 12))
       WHERE id=$1`,
      [auth.session.id],
    );
    return NextResponse.json({ ok: true });
  } catch (e) {
    return fail(e);
  }
}
