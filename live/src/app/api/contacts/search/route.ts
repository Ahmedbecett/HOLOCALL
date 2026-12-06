import { NextResponse } from 'next/server';
import { q } from '@/lib/db';
import { fail, requireSession } from '@/lib/api';

type Row = {
  id: string;
  username: string;
  display_name: string | null;
  online: boolean;
  relation: 'self' | 'friend' | 'request_sent' | 'request_received' | 'none';
  friendship_id: string | null;
};

export async function GET(req: Request) {
  try {
    const auth = await requireSession(req);
    if ('response' in auth) return auth.response;
    const me = auth.session.id;
    const url = new URL(req.url);
    const term = (url.searchParams.get('q') || '').trim();

    if (term.length < 2) {
      return NextResponse.json({ results: [], hint: 'اكتب حرفين على الأقل للبحث' });
    }

    const rows = await q<Row>(
      `SELECT u.id, u.username, u.display_name,
              (u.last_seen_at IS NOT NULL AND u.last_seen_at > now() - interval '3 minutes') AS online,
              CASE
                WHEN u.id = $1 THEN 'self'
                WHEN f.status = 'ACCEPTED' THEN 'friend'
                WHEN f.status = 'PENDING' AND f.requester_id = $1 THEN 'request_sent'
                WHEN f.status = 'PENDING' THEN 'request_received'
                ELSE 'none'
              END AS relation,
              f.id::text AS friendship_id
       FROM users u
       LEFT JOIN friendships f
         ON (f.requester_id = $1 AND f.receiver_id = u.id) OR (f.receiver_id = $1 AND f.requester_id = u.id)
       WHERE u.account_status = 'ACTIVE'
         AND (u.username ILIKE $2 OR u.display_name ILIKE $2)
         AND NOT EXISTS (
           SELECT 1 FROM blocks b
           WHERE (b.blocker_id = $1 AND b.blocked_user_id = u.id)
              OR (b.blocked_user_id = $1 AND b.blocker_id = u.id)
         )
       ORDER BY (u.id = $1) DESC, online DESC, u.username ASC
       LIMIT 20`,
      [me, `%${term}%`],
    );

    return NextResponse.json({
      results: rows.map((r) => ({
        id: r.id,
        username: r.username,
        displayName: r.display_name || r.username,
        online: r.online,
        relation: r.relation,
        friendshipId: r.friendship_id,
      })),
    });
  } catch (e) {
    return fail(e);
  }
}
