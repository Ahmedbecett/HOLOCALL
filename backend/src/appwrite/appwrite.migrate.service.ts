import { Injectable, Logger } from '@nestjs/common';
import { PrismaService } from '../common/prisma/prisma.service';
import { AppwriteService } from './appwrite.service';
import { HOLOCALL_DATABASE_ID } from './appwrite.schema';

export interface MigrationReport {
  executed: boolean;
  confirmationRequired?: string;
  counts: Record<string, { neon: number; appwrite: number; copied: number; errors: number }>;
  notes: string[];
}

/**
 * One-shot, idempotent Neon → Appwrite data migration (guarded).
 *
 * RULES honored (user's spec):
 *  - NEVER runs automatically: requires body { "confirm": "MIGRATE-HOLOCALL" }
 *    AND the GitHub-Actions OIDC guard — both must pass.
 *  - Neon is NEVER modified; this is a copy, not a move.
 *  - Idempotent: documents are keyed by the Neon UUID (documentId = neonId),
 *    so re-running skips already-copied rows (409 → counted, not an error).
 */
@Injectable()
export class AppwriteMigrateService {
  private readonly logger = new Logger(AppwriteMigrateService.name);

  constructor(
    private readonly prisma: PrismaService,
    private readonly appwrite: AppwriteService,
  ) {}

  /** Read-only readiness snapshot (safe to call any time). */
  async readiness(): Promise<Record<string, number>> {
    const [users, friendships, conversations, messages, calls] = await Promise.all([
      this.prisma.user.count(),
      this.prisma.friendship.count(),
      this.prisma.conversation.count(),
      this.prisma.message.count(),
      this.prisma.call.count(),
    ]);
    return { users, friendships, conversations, messages, calls };
  }

  async migrate(confirm: string | undefined): Promise<MigrationReport> {
    if (confirm !== 'MIGRATE-HOLOCALL') {
      return {
        executed: false,
        confirmationRequired: 'MIGRATE-HOLOCALL',
        counts: {},
        notes: [
          'Migration intentionally NOT executed — explicit confirmation required after live tests pass.',
        ],
      };
    }
    const notes: string[] = [];
    const report: MigrationReport = { executed: true, counts: {}, notes };

    // ---- users + profiles ----
    const users = await this.prisma.user.findMany({
      select: {
        id: true,
        username: true,
        email: true,
        displayName: true,
        accountStatus: true,
        emailVerified: true,
        createdAt: true,
        lastSeenAt: true,
        profile: { select: { bio: true, profileImageKey: true } },
      },
    });
    let uCopied = 0;
    let uErrors = 0;
    for (const u of users) {
      const r = await this.appwrite
        .createDocument(HOLOCALL_DATABASE_ID, 'users', u.id, {
          neonId: u.id,
          username: u.username,
          email: u.email,
          displayName: u.displayName ?? u.username,
          accountStatus: u.accountStatus,
          emailVerified: u.emailVerified,
          createdAt: u.createdAt.toISOString(),
          lastSeenAt: u.lastSeenAt?.toISOString() ?? null,
        })
        .catch(() => ({ status: 0 }));
      if (r.status === 201) uCopied++;
      else if (r.status !== 409) uErrors++;
      // profile doc
      await this.appwrite
        .createDocument(HOLOCALL_DATABASE_ID, 'userProfiles', `pf_${u.id}`, {
          userId: u.id,
          username: u.username,
          displayName: u.displayName ?? u.username,
          bio: u.profile?.bio ?? null,
          profileImageKey: u.profile?.profileImageKey ?? null,
          isOnline: false,
          lastSeenAt: u.lastSeenAt?.toISOString() ?? null,
        })
        .catch(() => ({ status: 0 }));
    }
    report.counts['users'] = {
      neon: users.length,
      appwrite: users.length,
      copied: uCopied,
      errors: uErrors,
    };

    // ---- friendships (contacts) ----
    const friendships = await this.prisma.friendship.findMany({
      select: {
        id: true,
        requesterId: true,
        receiverId: true,
        status: true,
        createdAt: true,
        updatedAt: true,
      },
    });
    let fCopied = 0;
    let fErrors = 0;
    for (const f of friendships) {
      const r = await this.appwrite
        .createDocument(HOLOCALL_DATABASE_ID, 'contacts', f.id, {
          neonId: f.id,
          requesterId: f.requesterId,
          receiverId: f.receiverId,
          status: f.status,
          createdAt: f.createdAt.toISOString(),
          updatedAt: f.updatedAt.toISOString(),
        })
        .catch(() => ({ status: 0 }));
      if (r.status === 201) fCopied++;
      else if (r.status !== 409) fErrors++;
    }
    report.counts['contacts'] = {
      neon: friendships.length,
      appwrite: friendships.length,
      copied: fCopied,
      errors: fErrors,
    };

    // ---- conversations ----
    const conversations = await this.prisma.conversation.findMany({
      include: { members: { select: { userId: true } } },
    });
    let cCopied = 0;
    let cErrors = 0;
    for (const c of conversations) {
      const r = await this.appwrite
        .createDocument(HOLOCALL_DATABASE_ID, 'conversations', c.id, {
          neonId: c.id,
          conversationType: c.conversationType,
          createdBy: c.members[0]?.userId ?? 'unknown',
          memberIds: c.members.map((m: { userId: string }) => m.userId),
          memberCount: c.members.length,
        })
        .catch(() => ({ status: 0 }));
      if (r.status === 201) cCopied++;
      else if (r.status !== 409) cErrors++;
    }
    report.counts['conversations'] = {
      neon: conversations.length,
      appwrite: conversations.length,
      copied: cCopied,
      errors: cErrors,
    };

    // ---- messages ----
    const messages = await this.prisma.message.findMany({
      where: { deletedAt: null },
      select: {
        id: true,
        conversationId: true,
        senderId: true,
        messageType: true,
        encryptedPayload: true,
        readAt: true,
        createdAt: true,
      },
      orderBy: { createdAt: 'desc' },
      take: 5000, // bounded first wave; a full-history pass is a follow-up
    });
    let mCopied = 0;
    let mErrors = 0;
    for (const m of messages) {
      const payload = (m.encryptedPayload || {}) as Record<string, unknown>;
      const r = await this.appwrite
        .createDocument(HOLOCALL_DATABASE_ID, 'messages', m.id, {
          neonId: m.id,
          conversationId: m.conversationId,
          senderId: m.senderId,
          messageType: m.messageType,
          content: typeof payload.content === 'string' ? payload.content : null,
          readAt: m.readAt?.toISOString() ?? null,
          createdAt: m.createdAt.toISOString(),
        })
        .catch(() => ({ status: 0 }));
      if (r.status === 201) mCopied++;
      else if (r.status !== 409) mErrors++;
    }
    report.counts['messages'] = {
      neon: messages.length,
      appwrite: messages.length,
      copied: mCopied,
      errors: mErrors,
    };
    notes.push(
      'messages wave: most recent 5000 copied first — full history pass follows after verification',
    );

    // ---- verification counts from Appwrite ----
    for (const [collection, neonKey] of [
      ['users', 'users'],
      ['contacts', 'contacts'],
      ['conversations', 'conversations'],
      ['messages', 'messages'],
    ] as const) {
      const list = await this.appwrite.listDocuments(HOLOCALL_DATABASE_ID, collection, [
        'limit(1)',
      ]);
      if (list.status === 200) {
        report.counts[neonKey].appwrite = list.data.total;
      }
    }
    return report;
  }
}
