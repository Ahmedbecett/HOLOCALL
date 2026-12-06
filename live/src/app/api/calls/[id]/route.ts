import { NextResponse } from 'next/server';
import { one, q } from '@/lib/db';
import { fail, requireSession } from '@/lib/api';

type Params = { params: Promise<{ id: string }> };

/**
 * GET  /api/calls/:id  → current state of a call (both sides poll this while
 *                        ringing / during the call; it is the source of truth)
 * POST /api/calls/:id  → transition: accept | reject | end
 */
export async function GET(req: Request, { params }: Params) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;
    const me = auth.session.id;
    const { id } = await params;

    const call = await one<{
      id: string;
      call_type: string;
      status: string;
      caller_id: string;
      receiver_id: string;
      created_at: string;
      answered_at: string | null;
      ended_at: string | null;
      end_reason: string | null;
      caller_name: string;
      receiver_name: string;
      caller_username: string;
      receiver_username: string;
    }>(
      `SELECT c.id, c.call_type, c.status, c.caller_id, c.receiver_id,
              c.created_at::text, c.answered_at::text, c.ended_at::text, c.end_reason,
              COALESCE(cu.display_name, cu.username) AS caller_name,
              COALESCE(ru.display_name, ru.username) AS receiver_name,
              cu.username AS caller_username, ru.username AS receiver_username
       FROM calls c
       JOIN users cu ON cu.id = c.caller_id
       JOIN users ru ON ru.id = c.receiver_id
       WHERE c.id = $1 AND (c.caller_id = $2 OR c.receiver_id = $2)`,
      [id, me],
    );

    if (!call) {
      return NextResponse.json(
        { error: { code: 'NOT_FOUND', message: 'المكالمة غير موجودة أو ليست لك' } },
        { status: 404 },
      );
    }

    // Auto-expire a ring nobody answered so the UI never sticks on "ringing".
    let status = call.status;
    if ((status === 'RINGING' || status === 'INITIATED') && call.created_at) {
      const age = (Date.now() - new Date(call.created_at).getTime()) / 1000;
      if (age > 45) {
        await q(
          `UPDATE calls SET status='MISSED', ended_at=now(), end_reason='TIMEOUT'
           WHERE id=$1 AND status IN ('RINGING','INITIATED')`,
          [id],
        );
        status = 'MISSED';
      }
    }

    const isCaller = call.caller_id === me;
    return NextResponse.json({
      call: {
        id: call.id,
        callType: call.call_type,
        status,
        isCaller,
        meId: me,
        peer: isCaller
          ? { id: call.receiver_id, displayName: call.receiver_name, username: call.receiver_username }
          : { id: call.caller_id, displayName: call.caller_name, username: call.caller_username },
        createdAt: call.created_at,
        answeredAt: call.answered_at,
        endedAt: call.ended_at,
        endReason: call.end_reason,
      },
    });
  } catch (e) {
    return fail(e);
  }
}

export async function POST(req: Request, { params }: Params) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;
    const me = auth.session.id;
    const { id } = await params;
    const { action } = (await req.json().catch(() => ({}))) as { action?: string };

    const call = await one<{ id: string; caller_id: string; receiver_id: string; status: string }>(
      `SELECT id, caller_id, receiver_id, status FROM calls
       WHERE id = $1 AND (caller_id = $2 OR receiver_id = $2)`,
      [id, me],
    );
    if (!call) {
      return NextResponse.json(
        { error: { code: 'NOT_FOUND', message: 'المكالمة غير موجودة' } },
        { status: 404 },
      );
    }

    if (action === 'accept') {
      if (call.receiver_id !== me) {
        return NextResponse.json(
          { error: { code: 'FORBIDDEN', message: 'المستلم فقط يمكنه الرد' } },
          { status: 403 },
        );
      }
      if (call.status === 'CONNECTED') return NextResponse.json({ ok: true, status: 'CONNECTED' });
      if (!['RINGING', 'INITIATED'].includes(call.status)) {
        return NextResponse.json(
          { error: { code: 'GONE', message: 'انتهت هذه المكالمة قبل الرد' } },
          { status: 409 },
        );
      }
      await q(
        `UPDATE calls SET status='CONNECTED', answered_at=now() WHERE id=$1`,
        [id],
      );
      return NextResponse.json({ ok: true, status: 'CONNECTED' });
    }

    if (action === 'reject') {
      if (call.receiver_id !== me) {
        return NextResponse.json(
          { error: { code: 'FORBIDDEN', message: 'المستلم فقط يمكنه الرفض' } },
          { status: 403 },
        );
      }
      await q(
        `UPDATE calls SET status='REJECTED', ended_at=now(), end_reason='USER_ENDED'
         WHERE id=$1 AND status IN ('RINGING','INITIATED')`,
        [id],
      );
      return NextResponse.json({ ok: true, status: 'REJECTED' });
    }

    if (action === 'end') {
      // The caller cancelling before answer = MISSED-ish REJECTED is wrong;
      // keep the honest terminal state names the backend uses.
      const cancelled = call.status === 'RINGING' || call.status === 'INITIATED';
      await q(
        `UPDATE calls SET status=$2, ended_at=now(), end_reason='USER_ENDED' WHERE id=$1`,
        [id, cancelled ? 'MISSED' : 'ENDED'],
      );
      return NextResponse.json({ ok: true, status: cancelled ? 'MISSED' : 'ENDED' });
    }

    return NextResponse.json(
      { error: { code: 'BAD_ACTION', message: 'الإجراء غير معروف' } },
      { status: 400 },
    );
  } catch (e) {
    return fail(e);
  }
}
