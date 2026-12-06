import { NextResponse } from 'next/server';
import { q, one } from '@/lib/db';
import { fail, requireSession, body, ApiError } from '@/lib/api';

type Params = { params: Promise<{ id: string }> };

async function membership(userId: string, conversationId: string) {
  return one<{ id: string }>(
    `SELECT id FROM conversation_members WHERE conversation_id=$1 AND user_id=$2`,
    [conversationId, userId],
  );
}

/** Messages in a conversation, oldest → newest (matches a chat viewport). */
export async function GET(req: Request, { params }: Params) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;
    const me = auth.session.id;
    const { id } = await params;
    if (!(await membership(me, id))) throw new ApiError(403, 'FORBIDDEN', 'لست عضوًا في هذه المحادثة');

    const rows = await q<{
      id: string;
      sender_id: string;
      sender_name: string;
      message_type: string;
      content: string | null;
      media_key: string | null;
      read_at: string | null;
      created_at: string;
    }>(
      `SELECT m.id, m.sender_id::text, COALESCE(u.display_name, u.username) AS sender_name,
              m.message_type, m.encrypted_payload->>'content' AS content,
              m.media_storage_key AS media_key, m.read_at::text, m.created_at::text
       FROM messages m JOIN users u ON u.id = m.sender_id
       WHERE m.conversation_id = $1 AND m.deleted_at IS NULL
       ORDER BY m.created_at DESC LIMIT 80`,
      [id],
    );

    return NextResponse.json({
      messages: rows
        .map((r) => ({
          id: r.id,
          senderId: r.sender_id,
          senderName: r.sender_name,
          type: r.message_type,
          content: r.content,
          mediaKey: r.media_key,
          readAt: r.read_at,
          createdAt: r.created_at,
          mine: r.sender_id === me,
        }))
        .reverse(),
    });
  } catch (e) {
    return fail(e);
  }
}

/** Send a message (text today; media when a media key exists). */
export async function POST(req: Request, { params }: Params) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;
    const me = auth.session.id;
    const { id } = await params;
    if (!(await membership(me, id))) throw new ApiError(403, 'FORBIDDEN', 'لست عضوًا في هذه المحادثة');

    const input = await body<{ content?: string; type?: string; mediaKey?: string }>(req);
    const content = (input.content || '').trim();
    const type = (input.type || 'TEXT').toUpperCase();
    if (!content && !input.mediaKey) throw new ApiError(400, 'EMPTY', 'اكتب رسالة أولًا');
    if (content.length > 4000) throw new ApiError(400, 'TOO_LONG', 'الرسالة طويلة جدًا (4000 حد أقصى)');

    const peer = await one<{ id: string }>(
      `SELECT cm.user_id AS id FROM conversation_members cm
       WHERE cm.conversation_id=$1 AND cm.user_id <> $2 LIMIT 1`,
      [id, me],
    );
    if (peer) {
      const blocked = await one<{ id: string }>(
        `SELECT id FROM blocks WHERE (blocker_id=$1 AND blocked_user_id=$2) OR (blocker_id=$2 AND blocked_user_id=$1) LIMIT 1`,
        [me, peer.id],
      );
      if (blocked) throw new ApiError(403, 'BLOCKED', 'لا يمكنك مراسلة هذا الشخص');
    }

    const row = await one<{
      id: string;
      created_at: string;
      sender_name: string;
    }>(
      `WITH ins AS (
         INSERT INTO messages (conversation_id, sender_id, message_type, encrypted_payload, media_storage_key, status)
         VALUES ($1,$2,$3,$4::jsonb,$5,'sent')
         RETURNING id, created_at, sender_id
       )
       SELECT ins.id, ins.created_at::text, COALESCE(u.display_name, u.username) AS sender_name
       FROM ins JOIN users u ON u.id = ins.sender_id`,
      [id, me, type, JSON.stringify({ content: content || null }), input.mediaKey || null],
    );
    await q(`UPDATE conversations SET updated_at = now() WHERE id=$1`, [id]);

    return NextResponse.json(
      {
        message: {
          id: row!.id,
          senderId: me,
          senderName: row!.sender_name,
          type,
          content,
          mediaKey: input.mediaKey || null,
          createdAt: row!.created_at,
          mine: true,
          readAt: null,
        },
      },
      { status: 201 },
    );
  } catch (e) {
    return fail(e);
  }
}

/** Mark all incoming messages as read (read receipts). */
export async function PATCH(req: Request, { params }: Params) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;
    const me = auth.session.id;
    const { id } = await params;
    if (!(await membership(me, id))) throw new ApiError(403, 'FORBIDDEN', 'لست عضوًا في هذه المحادثة');

    const input = await body<{ action?: string }>(req).catch(() => ({ action: 'read' }));
    if (input.action === 'pin') {
      const current = await one<{ pinned_at: string | null }>(
        `SELECT pinned_at::text FROM conversation_members WHERE conversation_id=$1 AND user_id=$2`,
        [id, me],
      );
      const next = current?.pinned_at ? null : new Date().toISOString();
      await q(
        `UPDATE conversation_members SET pinned_at=$3 WHERE conversation_id=$1 AND user_id=$2`,
        [id, me, next],
      );
      return NextResponse.json({ ok: true, pinned: Boolean(next) });
    }

    const res = await q<{ id: string }>(
      `UPDATE messages SET read_at = now()
       WHERE conversation_id=$1 AND sender_id <> $2 AND read_at IS NULL AND deleted_at IS NULL
       RETURNING id`,
      [id, me],
    );
    return NextResponse.json({ ok: true, marked: res.length });
  } catch (e) {
    return fail(e);
  }
}
