import { NextResponse } from 'next/server';
import { q, one } from '@/lib/db';
import { fail, requireSession, body, ApiError } from '@/lib/api';

/** Contacts = accepted friendships, with honest online state. */
export async function GET(req: Request) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;
    const me = auth.session.id;

    const rows = await q<{
      friendship_id: string;
      id: string;
      username: string;
      display_name: string | null;
      last_seen_at: string | null;
      online: boolean;
      avatar_status: string | null;
      unread: string;
      last_message: string | null;
      last_message_at: string | null;
    }>(
      `SELECT f.id AS friendship_id, u.id, u.username, u.display_name, u.last_seen_at,
              (u.last_seen_at IS NOT NULL AND u.last_seen_at > now() - interval '3 minutes') AS online,
              a.processing_status AS avatar_status,
              (SELECT count(*) FROM messages m
                 WHERE m.sender_id = u.id AND m.read_at IS NULL AND m.deleted_at IS NULL
                   AND m.conversation_id IN (SELECT conversation_id FROM conversation_members WHERE user_id = $1)
              )::text AS unread,
              (SELECT m.encrypted_payload->>'content' FROM messages m
                 WHERE m.conversation_id IN (
                   SELECT c.id FROM conversations c WHERE c.conversation_type='DIRECT'
                   AND EXISTS (SELECT 1 FROM conversation_members x WHERE x.conversation_id=c.id AND x.user_id=$1)
                   AND EXISTS (SELECT 1 FROM conversation_members y WHERE y.conversation_id=c.id AND y.user_id=u.id)
                 ) AND m.deleted_at IS NULL
                 ORDER BY m.created_at DESC LIMIT 1) AS last_message,
              (SELECT m.created_at::text FROM messages m
                 WHERE m.conversation_id IN (
                   SELECT c.id FROM conversations c WHERE c.conversation_type='DIRECT'
                   AND EXISTS (SELECT 1 FROM conversation_members x WHERE x.conversation_id=c.id AND x.user_id=$1)
                   AND EXISTS (SELECT 1 FROM conversation_members y WHERE y.conversation_id=c.id AND y.user_id=u.id)
                 ) AND m.deleted_at IS NULL
                 ORDER BY m.created_at DESC LIMIT 1) AS last_message_at
       FROM friendships f
       JOIN users u ON u.id = CASE WHEN f.requester_id = $1 THEN f.receiver_id ELSE f.requester_id END
       LEFT JOIN avatars a ON a.user_id = u.id
       WHERE f.status = 'ACCEPTED' AND (f.requester_id = $1 OR f.receiver_id = $1)
         AND u.account_status = 'ACTIVE'
       ORDER BY online DESC, u.display_name ASC NULLS LAST`,
      [me],
    );

    const pending = await q<{ id: string; username: string; display_name: string | null }>(
      `SELECT f.id, u.username, u.display_name
       FROM friendships f JOIN users u ON u.id = f.requester_id
       WHERE f.receiver_id = $1 AND f.status = 'PENDING' AND u.account_status = 'ACTIVE'
       ORDER BY f.created_at DESC`,
      [me],
    );

    return NextResponse.json({
      contacts: rows.map((r) => ({
        id: r.id,
        username: r.username,
        displayName: r.display_name || r.username,
        online: r.online,
        lastSeenAt: r.last_seen_at,
        avatarStatus: r.avatar_status,
        unread: Number(r.unread ?? 0),
        lastMessage: r.last_message,
        lastMessageAt: r.last_message_at,
      })),
      pending: pending.map((p) => ({
        friendshipId: p.id,
        username: p.username,
        displayName: p.display_name || p.username,
      })),
    });
  } catch (e) {
    return fail(e);
  }
}

/** Send / accept / reject a friend request, or remove a friend. */
export async function POST(req: Request) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;
    const me = auth.session.id;
    const input = await body<{ action?: string; userId?: string; friendshipId?: string }>(req);

    if (input.action === 'accept' || input.action === 'reject') {
      if (!input.friendshipId) throw new ApiError(400, 'MISSING_ID', 'معرّف الطلب مطلوب');
      const row = await one<{ id: string; requester_id: string; receiver_id: string }>(
        `SELECT id, requester_id, receiver_id FROM friendships WHERE id = $1`,
        [input.friendshipId],
      );
      if (!row || row.receiver_id !== me) {
        throw new ApiError(404, 'NOT_FOUND', 'الطلب غير موجود');
      }
      if (input.action === 'accept') {
        await q(`UPDATE friendships SET status='ACCEPTED', updated_at=now() WHERE id=$1`, [row.id]);
        return NextResponse.json({ ok: true, status: 'ACCEPTED' });
      }
      await q(`DELETE FROM friendships WHERE id=$1`, [row.id]);
      return NextResponse.json({ ok: true, status: 'REJECTED' });
    }

    if (input.action === 'remove') {
      if (!input.userId) throw new ApiError(400, 'MISSING_ID', 'معرّف المستخدم مطلوب');
      await q(
        `DELETE FROM friendships
         WHERE (requester_id=$1 AND receiver_id=$2) OR (requester_id=$2 AND receiver_id=$1)`,
        [me, input.userId],
      );
      return NextResponse.json({ ok: true, status: 'REMOVED' });
    }

    // Default action: send a friend request.
    const target = (input.userId || '').trim();
    if (!target) throw new ApiError(400, 'MISSING_ID', 'معرّف المستخدم مطلوب');
    if (target === me) throw new ApiError(400, 'SELF', 'لا يمكنك إضافة نفسك');

    const exists = await one<{ id: string }>(
      `SELECT id FROM users WHERE id = $1 AND account_status = 'ACTIVE'`,
      [target],
    );
    if (!exists) throw new ApiError(404, 'NOT_FOUND', 'المستخدم غير موجود');

    const existing = await one<{ id: string; status: string; requester_id: string }>(
      `SELECT id, status, requester_id FROM friendships
       WHERE (requester_id=$1 AND receiver_id=$2) OR (requester_id=$2 AND receiver_id=$1)`,
      [me, target],
    );

    if (existing?.status === 'ACCEPTED') {
      return NextResponse.json({ ok: true, status: 'ACCEPTED', already: true });
    }
    if (existing?.status === 'PENDING') {
      // The other side had already asked us: accept immediately.
      if (existing.requester_id === target) {
        await q(`UPDATE friendships SET status='ACCEPTED', updated_at=now() WHERE id=$1`, [existing.id]);
        return NextResponse.json({ ok: true, status: 'ACCEPTED', mutual: true });
      }
      return NextResponse.json({ ok: true, status: 'PENDING', already: true });
    }
    if (existing) {
      await q(`UPDATE friendships SET status='PENDING', requester_id=$2, updated_at=now() WHERE id=$1`, [
        existing.id,
        me,
      ]);
      return NextResponse.json({ ok: true, status: 'PENDING' });
    }

    await q(
      `INSERT INTO friendships (requester_id, receiver_id, status) VALUES ($1,$2,'PENDING')`,
      [me, target],
    );
    return NextResponse.json({ ok: true, status: 'PENDING' }, { status: 201 });
  } catch (e) {
    return fail(e);
  }
}
