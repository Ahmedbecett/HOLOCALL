import { q, one } from './db';
import { hashPassword } from './password';

/**
 * Idempotent demo content so a brand-new database still produces a useful app:
 * one demo friend, a small DIRECT conversation, a couple of calls.
 * Never touches real accounts; safe to call on every login.
 */

export const DEMO_ACCOUNT = {
  email: 'sara.demo@holocall.app',
  username: 'sara',
  displayName: 'سارة',
};

const DEMO_PASSWORD = process.env.DEMO_PASSWORD || 'HolocallDemo2026';
let cachedHash: string | null = null;

async function hash(): Promise<string> {
  if (!cachedHash) cachedHash = await hashPassword(DEMO_PASSWORD);
  return cachedHash;
}

export async function ensureDemoFriend(userId: string): Promise<{ id: string; username: string; displayName: string }> {
  const demo = await one<{ id: string; username: string; display_name: string | null }>(
    `SELECT id, username, display_name FROM users WHERE email = $1`,
    [DEMO_ACCOUNT.email],
  );

  const friendId = demo
    ? demo.id
    : (
        await one<{ id: string }>(
          `INSERT INTO users (username, email, password_hash, display_name, account_status)
           VALUES ($1,$2,$3,$4,'ACTIVE') RETURNING id`,
          [DEMO_ACCOUNT.username, DEMO_ACCOUNT.email, await hash(), DEMO_ACCOUNT.displayName],
        )
      )!.id;

  if (!demo) {
    await q(
      `INSERT INTO profiles (user_id, language, bio, privacy_settings)
       VALUES ($1,'ar',$2,'{}'::jsonb) ON CONFLICT (user_id) DO NOTHING`,
      [friendId, 'أحب التجربة مع الأصدقاء على HOLOCALL'],
    );
  }

  await q(
    `INSERT INTO friendships (requester_id, receiver_id, status, updated_at)
     SELECT $1,$2,'ACCEPTED',now()
     WHERE NOT EXISTS (SELECT 1 FROM friendships WHERE (requester_id=$1 AND receiver_id=$2) OR (requester_id=$2 AND receiver_id=$1))`,
    [userId, friendId],
  );

  return {
    id: friendId,
    username: demo?.username ?? DEMO_ACCOUNT.username,
    displayName: demo?.display_name ?? DEMO_ACCOUNT.displayName,
  };
}

export async function ensureDemoThread(userId: string): Promise<string | null> {
  const existing = await one<{ id: string }>(
    `SELECT c.id FROM conversations c
     WHERE c.conversation_type = 'DIRECT'
       AND (SELECT count(*) FROM conversation_members m WHERE m.conversation_id = c.id) = 2
       AND EXISTS (SELECT 1 FROM conversation_members m WHERE m.conversation_id = c.id AND m.user_id = $1)
       AND EXISTS (SELECT 1 FROM conversation_members m WHERE m.conversation_id = c.id AND m.user_id <> $1)
     LIMIT 1`,
    [userId],
  );
  if (existing) return existing.id;

  const friend = await ensureDemoFriend(userId);
  const conv = await one<{ id: string }>(
    `INSERT INTO conversations (conversation_type) VALUES ('DIRECT') RETURNING id`,
  );
  const convId = conv!.id;
  await q(
    `INSERT INTO conversation_members (conversation_id, user_id) VALUES ($1,$2),($1,$3)`,
    [convId, userId, friend.id],
  );
  await q(
    `INSERT INTO messages (conversation_id, sender_id, message_type, encrypted_payload, status, read_at)
     VALUES ($1,$2,'SYSTEM',$3::jsonb,'sent',now())`,
    [convId, friend.id, JSON.stringify({ content: 'تم إنشاء المحادثة — جاهزون للاتصال 🎧' })],
  );
  return convId;
}
