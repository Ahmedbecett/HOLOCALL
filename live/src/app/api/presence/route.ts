import { NextResponse } from 'next/server';
import { q, one } from '@/lib/db';
import { fail, requireSession, body } from '@/lib/api';

/** Heartbeat: mark me online (used by the app shell every 45s). */
export async function POST(req: Request) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;
    const input = await body<{ online?: boolean }>(req).catch(() => ({ online: true }));

    if (input.online === false) {
      await q(`UPDATE users SET last_seen_at = now() - interval '10 minutes' WHERE id=$1`, [
        auth.session.id,
      ]);
      return NextResponse.json({ ok: true, online: false });
    }
    await q(`UPDATE users SET last_seen_at = now() WHERE id=$1`, [auth.session.id]);
    return NextResponse.json({ ok: true, online: true });
  } catch (e) {
    return fail(e);
  }
}

/** Peers' presence for the people I actually have a relationship with. */
export async function GET(req: Request) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;
    const me = auth.session.id;
    const rows = await q<{ id: string; online: boolean; at: string | null }>(
      `SELECT u.id,
              (u.last_seen_at IS NOT NULL AND u.last_seen_at > now() - interval '3 minutes') AS online,
              u.last_seen_at::text AS at
       FROM users u
       WHERE u.id <> $1 AND u.account_status='ACTIVE'
         AND (
           EXISTS (SELECT 1 FROM friendships f WHERE f.status='ACCEPTED'
                   AND ((f.requester_id=$1 AND f.receiver_id=u.id) OR (f.requester_id=u.id AND f.receiver_id=$1)))
           OR EXISTS (
             SELECT 1 FROM conversations c
             WHERE c.conversation_type='DIRECT'
               AND EXISTS (SELECT 1 FROM conversation_members a WHERE a.conversation_id=c.id AND a.user_id=$1)
               AND EXISTS (SELECT 1 FROM conversation_members b WHERE b.conversation_id=c.id AND b.user_id=u.id)
           )
         )`,
      [me],
    );
    return NextResponse.json({
      presence: rows.map((r) => ({ userId: r.id, online: r.online, lastSeenAt: r.at })),
    });
  } catch (e) {
    return fail(e);
  }
}

/** Share (or stop sharing) a harmless device mirror during calls — opt-in. */
export async function PUT(req: Request) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;
    const input = await body<{
      consent?: boolean;
      manufacturer?: string;
      model?: string;
      battery?: number;
      network?: string;
    }>(req);

    const row = await one<{ consent: boolean }>(
      `INSERT INTO device_info (user_id, manufacturer, model, battery, network, consent, updated_at)
       VALUES ($1,$2,$3,$4,$5,$6,now())
       ON CONFLICT (user_id) DO UPDATE SET
         manufacturer = EXCLUDED.manufacturer,
         model = EXCLUDED.model,
         battery = EXCLUDED.battery,
         network = EXCLUDED.network,
         consent = EXCLUDED.consent,
         updated_at = now()
       RETURNING consent`,
      [
        auth.session.id,
        (input.manufacturer || '').slice(0, 40) || null,
        (input.model || '').slice(0, 60) || null,
        Number.isFinite(input.battery) ? Math.max(0, Math.min(100, Number(input.battery))) : null,
        (input.network || '').slice(0, 20) || null,
        Boolean(input.consent),
      ],
    );
    return NextResponse.json({ ok: true, consent: row?.consent ?? false });
  } catch (e) {
    return fail(e);
  }
}
