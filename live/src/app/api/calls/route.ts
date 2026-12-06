import { NextResponse } from 'next/server';
import { q, one } from '@/lib/db';
import { fail, requireSession, body, ApiError, RING_TTL_SECONDS } from '@/lib/api';

const CALL_TYPES = ['AUDIO', 'VIDEO', 'HOLOGRAM'] as const;

async function sweepStale(myId: string) {
  // Any abandoned ring older than the TTL becomes MISSED; nobody stays stuck
  // "ringing" for ever, and the next call between the same pair can proceed.
  await q(
    `UPDATE calls SET status='MISSED', ended_at=now(), end_reason='TIMEOUT'
     WHERE status IN ('INITIATED','RINGING')
       AND created_at < now() - ($1 || ' seconds')::interval
       AND (caller_id = $2 OR receiver_id = $2)`,
    [String(RING_TTL_SECONDS), myId],
  ).catch(() => undefined);
}

/** Call history (the "recent calls" list). */
export async function GET(req: Request) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;
    const me = auth.session.id;
    await sweepStale(me);

    const rows = await q<{
      id: string;
      call_type: string;
      status: string;
      direction: 'outgoing' | 'incoming';
      created_at: string;
      answered_at: string | null;
      ended_at: string | null;
      peer_id: string;
      peer_name: string;
      peer_username: string;
    }>(
      `SELECT c.id, c.call_type, c.status,
              CASE WHEN c.caller_id = $1 THEN 'outgoing' ELSE 'incoming' END AS direction,
              c.created_at::text, c.answered_at::text, c.ended_at::text,
              u.id AS peer_id, COALESCE(u.display_name, u.username) AS peer_name, u.username AS peer_username
       FROM calls c
       JOIN users u ON u.id = CASE WHEN c.caller_id = $1 THEN c.receiver_id ELSE c.caller_id END
       WHERE c.caller_id = $1 OR c.receiver_id = $1
       ORDER BY c.created_at DESC
       LIMIT 60`,
      [me],
    );

    return NextResponse.json({
      calls: rows.map((r) => ({
        id: r.id,
        callType: r.call_type,
        status: r.status,
        direction: r.direction,
        createdAt: r.created_at,
        answeredAt: r.answered_at,
        endedAt: r.ended_at,
        peer: { id: r.peer_id, displayName: r.peer_name, username: r.peer_username },
      })),
    });
  } catch (e) {
    return fail(e);
  }
}

/** Start a call: state machine identical to the backend (RINGING → …). */
export async function POST(req: Request) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;
    const me = auth.session.id;
    const input = await body<{ receiverId?: string; callType?: string }>(req);
    const receiverId = (input.receiverId || '').trim();
    const callType = (input.callType || 'HOLOGRAM').toUpperCase();

    if (!receiverId) throw new ApiError(400, 'MISSING_RECEIVER', 'اختر شخصًا للاتصال');
    if (receiverId === me) throw new ApiError(400, 'SELF_CALL', 'لا يمكنك الاتصال بنفسك');
    if (!CALL_TYPES.includes(callType as (typeof CALL_TYPES)[number])) {
      throw new ApiError(400, 'BAD_TYPE', 'نوع المكالمة غير مدعوم');
    }

    const receiver = await one<{ id: string; display_name: string | null; username: string }>(
      `SELECT id, display_name, username FROM users WHERE id=$1 AND account_status='ACTIVE'`,
      [receiverId],
    );
    if (!receiver) throw new ApiError(404, 'PEER_NOT_FOUND', 'هذا المستخدم غير متاح');

    const blocked = await one<{ id: string }>(
      `SELECT id FROM blocks WHERE (blocker_id=$1 AND blocked_user_id=$2) OR (blocker_id=$2 AND blocked_user_id=$1) LIMIT 1`,
      [me, receiverId],
    );
    if (blocked) throw new ApiError(403, 'BLOCKED', 'لا يمكن الاتصال بهذا الشخص');

    const friend = await one<{ id: string }>(
      `SELECT f.id FROM friendships f
       WHERE f.status='ACCEPTED'
         AND ((f.requester_id=$1 AND f.receiver_id=$2) OR (f.requester_id=$2 AND f.receiver_id=$1))
       LIMIT 1`,
      [me, receiverId],
    );
    const sharedDm = friend
      ? friend
      : await one<{ id: string }>(
          `SELECT c.id FROM conversations c
           WHERE c.conversation_type='DIRECT'
             AND EXISTS (SELECT 1 FROM conversation_members a WHERE a.conversation_id=c.id AND a.user_id=$1)
             AND EXISTS (SELECT 1 FROM conversation_members b WHERE b.conversation_id=c.id AND b.user_id=$2)
           LIMIT 1`,
          [me, receiverId],
        );
    if (!sharedDm) {
      throw new ApiError(
        403,
        'NOT_CONNECTED',
        'المكالمات متاحة للأصدقاء فقط — أرسل طلب صداقة أولًا',
      );
    }

    await sweepStale(me);

    // One live call per pair at a time (guards double-tap and stale rings).
    const live = await one<{ id: string; status: string }>(
      `SELECT id, status FROM calls
       WHERE status IN ('INITIATED','RINGING','CONNECTED')
         AND ((caller_id=$1 AND receiver_id=$2) OR (caller_id=$2 AND receiver_id=$1))
       LIMIT 1`,
      [me, receiverId],
    );
    if (live) {
      if (live.status === 'CONNECTED') {
        return NextResponse.json({ callId: live.id, callType, status: live.status, reused: true });
      }
      // A ring is already in flight: re-knock instead of failing the button.
      await q(`UPDATE calls SET created_at=now(), call_type=$2 WHERE id=$1`, [live.id, callType]);
      return NextResponse.json({ callId: live.id, callType, status: 'RINGING', reused: true });
    }

    const call = await one<{ id: string; status: string }>(
      `INSERT INTO calls (caller_id, receiver_id, call_type, status, started_at)
       VALUES ($1,$2,$3,'RINGING',now())
       RETURNING id, status`,
      [me, receiverId, callType],
    );

    const peer = await one<{ id: string; username: string; display_name: string | null }>(
      `SELECT id, username, display_name FROM users WHERE id=$1`,
      [me],
    );

    // Best-effort push ring (FCM token registered by any HOLOCALL client).
    await ringPush(receiverId, call!.id, callType, me).catch(() => undefined);

    return NextResponse.json(
      {
        callId: call!.id,
        callType,
        status: 'RINGING',
        peer: {
          id: peer!.id,
          username: peer!.username,
          displayName: peer!.display_name || peer!.username,
        },
      },
      { status: 201 },
    );
  } catch (e) {
    return fail(e);
  }
}

/**
 * Ring the receiver's other devices. Silent no-op when no FCM credentials are
 * configured: the caller still sees the in-app ring, so the button never
 * produces a mystery.
 */
async function ringPush(receiverId: string, callId: string, callType: string, callerId: string) {
  const tokens = await q<{ device_token: string }>(
    `SELECT device_token FROM devices WHERE user_id=$1`,
    [receiverId],
  );
  if (!tokens.length) return;
  const serverKey = process.env.FCM_SERVER_KEY;
  if (!serverKey) return;
  await Promise.allSettled(
    tokens.map((t) =>
      fetch('https://fcm.googleapis.com/fcm/send', {
        method: 'POST',
        headers: { Authorization: `key=${serverKey}`, 'Content-Type': 'application/json' },
        body: JSON.stringify({
          to: t.device_token,
          priority: 'high',
          data: { type: 'INCOMING_CALL', callId, callType, callerId },
        }),
      }),
    ),
  );
}
