import { NextResponse } from 'next/server';
import { q, one } from '@/lib/db';
import { fail, requireSession, body, ApiError } from '@/lib/api';

type Row = {
  id: string;
  conversation_type: string;
  updated_at: string;
  peer_id: string | null;
  peer_name: string | null;
  peer_username: string | null;
  member_count: string;
  unread: string;
  last_content: string | null;
  last_type: string | null;
  last_sender_id: string | null;
  last_at: string | null;
  pinned: boolean;
};

/** Conversations list, Messenger-style: last message, unread, honest ordering. */
export async function GET(req: Request) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;
    const me = auth.session.id;

    const rows = await q<Row>(
      `SELECT c.id, c.conversation_type, c.updated_at::text,
              (SELECT u.id FROM conversation_members m JOIN users u ON u.id = m.user_id
                WHERE m.conversation_id = c.id AND m.user_id <> $1 LIMIT 1) AS peer_id,
              (SELECT COALESCE(u.display_name, u.username) FROM conversation_members m JOIN users u ON u.id = m.user_id
                WHERE m.conversation_id = c.id AND m.user_id <> $1 LIMIT 1) AS peer_name,
              (SELECT u.username FROM conversation_members m JOIN users u ON u.id = m.user_id
                WHERE m.conversation_id = c.id AND m.user_id <> $1 LIMIT 1) AS peer_username,
              (SELECT count(*) FROM conversation_members m WHERE m.conversation_id = c.id)::text AS member_count,
              (SELECT count(*) FROM messages m
                WHERE m.conversation_id = c.id AND m.sender_id <> $1
                  AND m.read_at IS NULL AND m.deleted_at IS NULL)::text AS unread,
              (SELECT m.encrypted_payload->>'content' FROM messages m
                WHERE m.conversation_id = c.id AND m.deleted_at IS NULL
                ORDER BY m.created_at DESC LIMIT 1) AS last_content,
              (SELECT m.message_type FROM messages m
                WHERE m.conversation_id = c.id AND m.deleted_at IS NULL
                ORDER BY m.created_at DESC LIMIT 1) AS last_type,
              (SELECT m.sender_id::text FROM messages m
                WHERE m.conversation_id = c.id AND m.deleted_at IS NULL
                ORDER BY m.created_at DESC LIMIT 1) AS last_sender_id,
              (SELECT m.created_at::text FROM messages m
                WHERE m.conversation_id = c.id AND m.deleted_at IS NULL
                ORDER BY m.created_at DESC LIMIT 1) AS last_at,
              EXISTS (SELECT 1 FROM conversation_members m WHERE m.conversation_id=c.id AND m.user_id=$1 AND m.pinned_at IS NOT NULL) AS pinned
       FROM conversations c
       WHERE EXISTS (SELECT 1 FROM conversation_members m WHERE m.conversation_id = c.id AND m.user_id = $1)
       ORDER BY pinned DESC, COALESCE(
         (SELECT max(m.created_at) FROM messages m WHERE m.conversation_id = c.id), c.updated_at
       ) DESC
       LIMIT 100`,
      [me],
    );

    return NextResponse.json({
      conversations: rows.map((r) => ({
        id: r.id,
        type: r.conversation_type,
        pinned: r.pinned,
        peer: r.peer_id
          ? { id: r.peer_id, displayName: r.peer_name || r.peer_username, username: r.peer_username }
          : null,
        memberCount: Number(r.member_count ?? 0),
        unread: Number(r.unread ?? 0),
        lastMessage: r.last_at
          ? {
              content: r.last_content,
              type: r.last_type,
              senderId: r.last_sender_id,
              mine: r.last_sender_id === me,
              at: r.last_at,
            }
          : null,
      })),
    });
  } catch (e) {
    return fail(e);
  }
}

/** Open (or reuse) a DIRECT conversation with a contact. */
export async function POST(req: Request) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;
    const me = auth.session.id;
    const input = await body<{ userId?: string }>(req);
    const peer = (input.userId || '').trim();
    if (!peer) throw new ApiError(400, 'MISSING_PEER', 'اختر شخصًا');
    if (peer === me) throw new ApiError(400, 'SELF', 'لا يمكنك محادثة نفسك');

    const target = await one<{ id: string; display_name: string | null; username: string }>(
      `SELECT id, display_name, username FROM users WHERE id=$1 AND account_status='ACTIVE'`,
      [peer],
    );
    if (!target) throw new ApiError(404, 'NOT_FOUND', 'المستخدم غير موجود');

    const existing = await one<{ id: string }>(
      `SELECT c.id FROM conversations c
       WHERE c.conversation_type='DIRECT'
         AND EXISTS (SELECT 1 FROM conversation_members a WHERE a.conversation_id=c.id AND a.user_id=$1)
         AND EXISTS (SELECT 1 FROM conversation_members b WHERE b.conversation_id=c.id AND b.user_id=$2)
         AND (SELECT count(*) FROM conversation_members z WHERE z.conversation_id=c.id) = 2
       LIMIT 1`,
      [me, peer],
    );
    if (existing) {
      return NextResponse.json({ conversationId: existing.id, created: false });
    }

    const created = await one<{ id: string }>(
      `INSERT INTO conversations (conversation_type) VALUES ('DIRECT') RETURNING id`,
    );
    await q(
      `INSERT INTO conversation_members (conversation_id, user_id) VALUES ($1,$2),($1,$3)
       ON CONFLICT DO NOTHING`,
      [created!.id, me, peer],
    );
    return NextResponse.json({ conversationId: created!.id, created: true }, { status: 201 });
  } catch (e) {
    return fail(e);
  }
}
