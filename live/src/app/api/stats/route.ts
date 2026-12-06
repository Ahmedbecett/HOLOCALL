import { NextResponse } from 'next/server';
import { one, q } from '@/lib/db';
import { fail, requireSession } from '@/lib/api';

/** Real per-user activity numbers for the dashboard (no invented metrics). */
export async function GET(req: Request) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;
    const me = auth.session.id;

    const totals = await one<{
      friends: string;
      messages: string;
      minutes: string;
      calls: string;
      missed: string;
    }>(
      `SELECT
        (SELECT count(*) FROM friendships f WHERE f.status='ACCEPTED' AND (f.requester_id=$1 OR f.receiver_id=$1))::text AS friends,
        (SELECT count(*) FROM messages m JOIN conversation_members cm ON cm.conversation_id=m.conversation_id AND cm.user_id=$1 WHERE m.sender_id=$1 AND m.deleted_at IS NULL)::text AS messages,
        (SELECT COALESCE(sum(EXTRACT(EPOCH FROM (COALESCE(c.ended_at, now()) - c.answered_at))),0)::text
           FROM calls c WHERE c.answered_at IS NOT NULL AND (c.caller_id=$1 OR c.receiver_id=$1)) AS minutes,
        (SELECT count(*) FROM calls c WHERE c.caller_id=$1 OR c.receiver_id=$1)::text AS calls,
        (SELECT count(*) FROM calls c WHERE c.receiver_id=$1 AND c.status='MISSED')::text AS missed`,
      [me],
    );

    const week = await q<{ day: string; calls: string; messages: string }>(
      `WITH days AS (
         SELECT generate_series(current_date - 6, current_date, interval '1 day')::date AS d
       )
       SELECT to_char(d, 'YYYY-MM-DD') AS day,
         (SELECT count(*) FROM calls c
           WHERE (c.caller_id=$1 OR c.receiver_id=$1) AND c.created_at::date = d)::text AS calls,
         (SELECT count(*) FROM messages m
           JOIN conversation_members cm ON cm.conversation_id=m.conversation_id AND cm.user_id=$1
           WHERE m.created_at::date = d AND m.deleted_at IS NULL)::text AS messages
       FROM days ORDER BY d`,
      [me],
    );

    return NextResponse.json({
      totals: {
        friends: Number(totals?.friends ?? 0),
        messages: Number(totals?.messages ?? 0),
        callMinutes: Math.round(Number(totals?.minutes ?? 0) / 60),
        calls: Number(totals?.calls ?? 0),
        missed: Number(totals?.missed ?? 0),
      },
      week: week.map((w) => ({
        day: w.day,
        calls: Number(w.calls),
        messages: Number(w.messages),
      })),
    });
  } catch (e) {
    return fail(e);
  }
}
