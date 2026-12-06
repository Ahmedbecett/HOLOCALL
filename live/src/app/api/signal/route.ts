import { NextResponse } from 'next/server';
import { q, one } from '@/lib/db';
import { fail, requireSession, body, ApiError } from '@/lib/api';

/**
 * Serverless signaling relay.
 *
 * The Node server (`server.js`) hosts a real WebSocket at /ws. Some hosts —
 * notably Vercel's serverless runtime — cannot keep that socket open, so the
 * very same SDP/ICE frames are also relayed through Postgres:
 *
 *   POST /api/signal  { room, type, payload }   → enqueue a frame for the room
 *   GET  /api/signal?room=<callId>&after=<id>   → frames newer than `after`
 *
 * Authorization is identical to the socket: the JWT must belong to the caller
 * or the receiver of that call. Frames are short-lived (pruned after 10 min)
 * and every row is scoped to one call room, so nothing is broadcast globally.
 */

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const RELAY_TYPES = new Set(['offer', 'answer', 'ice', 'hangup', 'accept', 'reject', 'presence']);

async function authorize(userId: string, room: string) {
  if (!UUID_RE.test(room)) throw new ApiError(400, 'BAD_ROOM', 'معرّف غرفة غير صالح');
  const row = await one<{ id: string }>(
    `SELECT id FROM calls WHERE id = $1 AND (caller_id = $2 OR receiver_id = $2) LIMIT 1`,
    [room, userId],
  );
  if (!row) throw new ApiError(403, 'ROOM_FORBIDDEN', 'لا تملك صلاحية هذه المكالمة');
}

type Frame = { room?: string; type?: string; payload?: Record<string, unknown> };

export async function POST(req: Request) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;
    const me = auth.session.id;
    const input = await body<Frame>(req);
    const room = String(input.room || '');
    const type = String(input.type || '');
    if (!RELAY_TYPES.has(type)) throw new ApiError(400, 'BAD_TYPE', 'نوع إشارة غير معروف');
    await authorize(me, room);

    await q(
      `INSERT INTO signal_messages (room, from_user, type, payload) VALUES ($1,$2,$3,$4::jsonb)`,
      [room, me, type, JSON.stringify(input.payload ?? {})],
    );
    // Sending a frame also proves we are in the room right now.
    await q(
      `INSERT INTO signal_presence (room, user_id, last_seen) VALUES ($1,$2,now())
       ON CONFLICT (room, user_id) DO UPDATE SET last_seen = now()`,
      [room, me],
    ).catch(() => undefined);
    // Cheap housekeeping: the relay never needs more than a few minutes of history.
    await q(
      `DELETE FROM signal_messages WHERE room = $1 AND created_at < now() - interval '10 minutes'`,
      [room],
    ).catch(() => undefined);

    return NextResponse.json({ ok: true }, { status: 202 });
  } catch (e) {
    return fail(e);
  }
}

export async function GET(req: Request) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;
    const me = auth.session.id;
    const url = new URL(req.url);
    const room = String(url.searchParams.get('room') || '');
    const after = Number(url.searchParams.get('after') || 0);
    await authorize(me, room);

    // Presence: who is currently in the room (heartbeat < 25 s old).
    await q(
      `INSERT INTO signal_presence (room, user_id, last_seen) VALUES ($1,$2,now())
       ON CONFLICT (room, user_id) DO UPDATE SET last_seen = now()`,
      [room, me],
    );

    const [rows, peers] = await Promise.all([
      q<{ id: string; type: string; payload: Record<string, unknown>; from_user: string }>(
        `SELECT id::text, type, payload, from_user
           FROM signal_messages
          WHERE room = $1 AND id > $2::bigint AND from_user <> $3
          ORDER BY id ASC
          LIMIT 100`,
        [room, Number.isFinite(after) ? after : 0, me],
      ),
      q<{ user_id: string }>(
        `SELECT user_id FROM signal_presence
          WHERE room = $1 AND last_seen > now() - interval '25 seconds'`,
        [room],
      ),
    ]);

    return NextResponse.json({
      messages: rows.map((r) => ({ id: Number(r.id), type: r.type, payload: r.payload, from: r.from_user })),
      peers: peers.map((p) => p.user_id).filter((id) => id !== me),
      lastId: rows.length ? Number(rows[rows.length - 1].id) : null,
    });
  } catch (e) {
    return fail(e);
  }
}

/** Leaving a call removes our presence row so the peer sees us go immediately. */
export async function DELETE(req: Request) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;
    const me = auth.session.id;
    const room = String(new URL(req.url).searchParams.get('room') || '');
    if (UUID_RE.test(room)) {
      await q(`DELETE FROM signal_presence WHERE room = $1 AND user_id = $2`, [room, me]);
    }
    return new NextResponse(null, { status: 204 });
  } catch (e) {
    return fail(e);
  }
}
