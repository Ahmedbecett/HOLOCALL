import { NextResponse } from 'next/server';
import { one } from '@/lib/db';
import { fail, requireSession, RING_TTL_SECONDS } from '@/lib/api';

/**
 * The ring the receiver polls. Push (FCM) is the fast path; this endpoint is
 * the guaranteed one — it makes the phone ring even with zero push setup, as
 * long as the app is open. Same contract as the Nest backend.
 */
export async function GET(req: Request) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;

    const row = await one<{
      id: string;
      call_type: string;
      status: string;
      caller_id: string;
      caller_name: string;
      caller_username: string;
      created_at: string;
    }>(
      `SELECT c.id, c.call_type, c.status, c.caller_id,
              COALESCE(u.display_name, u.username) AS caller_name, u.username AS caller_username,
              c.created_at::text
       FROM calls c JOIN users u ON u.id = c.caller_id
       WHERE c.receiver_id = $1
         AND c.status IN ('INITIATED','RINGING')
         AND c.created_at > now() - ($2 || ' seconds')::interval
       ORDER BY c.created_at DESC
       LIMIT 1`,
      [auth.session.id, String(RING_TTL_SECONDS)],
    );

    if (!row) return NextResponse.json({ call: null });
    return NextResponse.json({
      call: {
        callId: row.id,
        callType: row.call_type,
        status: row.status,
        createdAt: row.created_at,
        callerId: row.caller_id,
        callerName: row.caller_name,
        callerUsername: row.caller_username,
      },
    });
  } catch (e) {
    return fail(e);
  }
}
