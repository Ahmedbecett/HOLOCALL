/**
 * FRIEND REQUEST SYSTEM — end-to-end verification with two REAL accounts.
 *
 * Runs against the CI Postgres (schema synced by `prisma db push`) through
 * the real HTTP pipeline (supertest → Nest guards → Prisma), proving the
 * exact chain the Android app uses:
 *
 *  1. A sends a friend request to B (201, PENDING).
 *  2. Search annotates direction: A→PENDING_SENT, B→PENDING_RECEIVED
 *     (with the friendship row id — the accept/decline target).
 *  3. Duplicate send → 409; self-send → 400 (server-side, not UI).
 *  4. B accepts → friendship ACCEPTED; double-accept → 409 (no re-processing).
 *  5. A and B appear in EACH OTHER'S contacts (GET /contacts).
 *  6. A and B open a DIRECT conversation and exchange messages.
 *  7. Reject flow: C→D, D rejects → no friendship, re-accept → 409,
 *     and C may re-send later (REJECTED row resets to PENDING).
 *
 * Diagnostics: every HTTP call emits `::notice::` / `::error::` Actions
 * annotations because the blob-log download is not always available.
 */
/* eslint-disable @typescript-eslint/no-explicit-any */
import { Test, TestingModule } from '@nestjs/testing';
import { INestApplication, ValidationPipe } from '@nestjs/common';
import * as request from 'supertest';
import { AppModule } from '../src/app.module';

type Res = { status: number; body: any };

/** Log failures to the annotation channel (job logs may be unreadable).
 *  Only errors are annotated — Actions caps annotations per step (~10). */
function note(label: string, res: Res, okStatuses: number[]) {
  if (!okStatuses.includes(res.status)) {
    const head = JSON.stringify(res.body || {}).slice(0, 240);
    console.log(`::error::FRN ${label} UNEXPECTED HTTP ${res.status} body=${head}`);
  }
}

const rnd = () => Math.random().toString(36).slice(2, 8);
const auth = (token: string) => ({ Authorization: `Bearer ${token}` });

let APP: INestApplication;

async function call(
  label: string,
  method: 'get' | 'post',
  path: string,
  opts: { token?: string; body?: any; ok: number[] },
): Promise<Res> {
  let req = request(APP.getHttpServer())[method](path);
  if (opts.token) req = req.set(auth(opts.token));
  if (opts.body !== undefined) req = req.send(opts.body);
  const res: Res = await req;
  note(label, res, opts.ok);
  return res;
}

async function registerAccount(label: string) {
  const r = rnd();
  const dto = {
    username: `fr_${label}_${r}`.slice(0, 30),
    email: `fr-${label}-${r}@test.holocall.app`,
    password: 'TestPass123',
    displayName: `Friend Test ${label} ${r}`,
  };
  const reg = await call(`register ${dto.username}`, 'post', '/api/v1/auth/register', {
    body: dto,
    ok: [201],
  });
  if (reg.status !== 201) {
    throw new Error(`register ${dto.username} failed: HTTP ${reg.status}`);
  }
  const token: string = reg.body.accessToken;
  if (!token) throw new Error(`register ${dto.username}: no accessToken in response`);

  const me = await call(`users/me ${label}`, 'get', '/api/v1/users/me', { token, ok: [200] });
  const id: string = me.body.id;
  if (!id) throw new Error(`users/me ${label}: no id — ${JSON.stringify(me.body).slice(0, 200)}`);

  return {
    id,
    token,
    username: dto.username,
    email: dto.email,
    password: dto.password,
    refreshToken: reg.body.refreshToken as string | undefined,
  };
}

/** Labeled equality — mismatches surface as annotations. */
function eq<T>(label: string, actual: T, expected: T): void {
  if (actual !== expected) {
    console.log(`::error::FRN EQ ${label}: expected ${JSON.stringify(expected)} got ${JSON.stringify(actual)}`);
  }
  expect(actual).toBe(expected);
}

const SEARCH_OK = (res: Res, otherId: string, expected: string, wantReqId: boolean) => {
  const users: any[] = Array.isArray(res.body) ? res.body : [];
  const hit = users.find((u) => u.id === otherId);
  if (!hit) {
    console.log(`::error::FRN search: other user ${otherId} NOT in results (${users.length} rows)`);
    return false;
  }
  if (hit.friendshipStatus !== expected) {
    console.log(
      `::error::FRN search: expected ${expected} got ${hit.friendshipStatus} (body=${JSON.stringify(hit).slice(0, 200)})`,
    );
    return false;
  }
  if (wantReqId && !hit.friendshipRequestId) {
    console.log('::error::FRN search: PENDING_RECEIVED row missing friendshipRequestId');
    return false;
  }
  return true;
};

jest.setTimeout(180000);

describe('Friend request system (e2e, two real accounts)', () => {
  beforeAll(async () => {
    const moduleFixture: TestingModule = await Test.createTestingModule({
      imports: [AppModule],
    }).compile();
    APP = moduleFixture.createNestApplication();
    APP.setGlobalPrefix('api/v1');
    APP.useGlobalPipes(new ValidationPipe({ whitelist: true }));
    await APP.init();
    console.log('::notice::FRN app booted for friend-flow e2e');
  }, 120000);

  afterAll(async () => {
    // Known Bull 4 + Redis teardown race: queue.close() fires a `client
    // setname` on the closing blocking client ("Stream isn't writeable and
    // enableOfflineQueue options is false") as an unhandled rejection, which
    // jest-circus counts as a suite failure AFTER all tests have passed.
    // Tests have already reported their verdicts — detach jest's handlers and
    // swallow only that shutdown noise.
    const swallow = (err: unknown) => {
      const msg = (err as Error)?.message || String(err);
      if (!/Stream isn't writeable|Connection is closed|enableOfflineQueue/i.test(msg)) {
        console.log(`::error::FRN unexpected teardown error: ${msg.slice(0, 200)}`);
      } else {
        console.log('::notice::FRN swallowed Bull/Redis teardown race');
      }
    };
    process.on('unhandledRejection', swallow);
    process.on('uncaughtException', swallow);
    try {
      await APP.close();
    } catch (err) {
      swallow(err);
    }
    // Let async shutdown events settle before jest force-exits.
    await new Promise((r) => setTimeout(r, 500));
  });

  it('send → direction-aware search → accept → contacts → chat (full accept flow)', async () => {
    try {
      await acceptFlow();
    } catch (err) {
      console.log(`::error::FRN T1 FAIL: ${(err as Error).message?.slice(0, 300)}`);
      throw err;
    }
    console.log('::notice::FRN T1 PASS — full accept flow verified');
  });

  async function acceptFlow() {
    const A = await registerAccount('A');
    const B = await registerAccount('B');
    console.log(`::notice::FRN ids A=${A.id} B=${B.id}`);

    // 1) A searches B → no relationship yet
    const s0 = await call('search before', 'get', `/api/v1/users/search?q=${B.username}`, {
      token: A.token,
      ok: [200],
    });
    eq('s0.status', s0.status, 200);
    expect(SEARCH_OK(s0, B.id, 'NONE', false)).toBe(true);

    // 2) A sends the friend request
    const send = await call('A sends request', 'post', '/api/v1/contacts/requests', {
      token: A.token,
      body: { userId: B.id },
      ok: [201],
    });
    eq('send.status', send.status, 201);
    eq('send.body.status', send.body.status, 'PENDING');
    eq('send.body.requesterId', send.body.requesterId, A.id);
    eq('send.body.receiverId', send.body.receiverId, B.id);
    const requestId: string = send.body.id;

    // 3) Direction-aware search
    const sA = await call('search as A (sent)', 'get', `/api/v1/users/search?q=${B.username}`, {
      token: A.token,
      ok: [200],
    });
    expect(SEARCH_OK(sA, B.id, 'PENDING_SENT', false)).toBe(true);

    const sB = await call('search as B (received)', 'get', `/api/v1/users/search?q=${A.username}`, {
      token: B.token,
      ok: [200],
    });
    expect(SEARCH_OK(sB, A.id, 'PENDING_RECEIVED', true)).toBe(true);

    // 4) Server-side guards
    const dup = await call('duplicate send', 'post', '/api/v1/contacts/requests', {
      token: A.token,
      body: { userId: B.id },
      ok: [409],
    });
    expect(dup.status).toBe(409);

    const selfSend = await call('self send', 'post', '/api/v1/contacts/requests', {
      token: A.token,
      body: { userId: A.id },
      ok: [400],
    });
    expect(selfSend.status).toBe(400);

    // 5) B's incoming list contains A
    const incoming = await call('B incoming list', 'get', '/api/v1/contacts/requests', {
      token: B.token,
      ok: [200],
    });
    expect(
      (incoming.body as any[]).some((r) => r.id === requestId && r.requester.id === A.id),
    ).toBe(true);

    // 6) B accepts — the only party allowed (server checks receiverId)
    const acc = await call(`B accepts ${requestId}`, 'post', `/api/v1/contacts/requests/${requestId}/accept`, {
      token: B.token,
      ok: [201],
    });
    eq('acc.status', acc.status, 201);
    eq('acc.body.status', acc.body.status, 'ACCEPTED');

    // 7) Double-accept refused (no re-processing)
    const acc2 = await call('double accept', 'post', `/api/v1/contacts/requests/${requestId}/accept`, {
      token: B.token,
      ok: [409],
    });
    expect(acc2.status).toBe(409);

    // 8) The requester cannot accept their own request
    const accWrong = await call('requester self-accept', 'post', `/api/v1/contacts/requests/${requestId}/accept`, {
      token: A.token,
      ok: [404, 409],
    });
    expect(accWrong.status).toBeGreaterThanOrEqual(400);

    // 9) BOTH sides see each other in contacts
    const cA = await call('contacts A', 'get', '/api/v1/contacts', { token: A.token, ok: [200] });
    expect((cA.body.items as any[]).some((c) => c.id === B.id)).toBe(true);

    const cB = await call('contacts B', 'get', '/api/v1/contacts', { token: B.token, ok: [200] });
    expect((cB.body.items as any[]).some((c) => c.id === A.id)).toBe(true);

    // 10) Chat: A opens a DIRECT conversation with B and sends a message
    const conv = await call('A creates DM', 'post', '/api/v1/conversations', {
      token: A.token,
      body: { otherUserId: B.id },
      ok: [200, 201],
    });
    const conversationId: string = conv.body?.id;
    if (!conversationId) {
      console.log(`::error::FRN conv.id missing — body=${JSON.stringify(conv.body).slice(0, 240)}`);
    }
    expect(conversationId).toBeTruthy();

    const msg = await call('A sends message', 'post', `/api/v1/conversations/${conversationId}/messages`, {
      token: A.token,
      body: { content: 'hello from A', messageType: 'TEXT' },
      ok: [200, 201],
    });
    // Message text is stored inside the E2E payload field
    eq('msg.body.encryptedPayload.content', msg.body?.encryptedPayload?.content, 'hello from A');

    const msgs = await call('B reads messages', 'get', `/api/v1/conversations/${conversationId}/messages`, {
      token: B.token,
      ok: [200],
    });
    const msgList: any[] = Array.isArray(msgs.body) ? msgs.body : (msgs.body?.items ?? []);
    const found = msgList.some((m) => m?.encryptedPayload?.content === 'hello from A');
    if (!found) {
      console.log(`::error::FRN B-reads: message not in list — body=${JSON.stringify(msgs.body).slice(0, 240)}`);
    }
    expect(found).toBe(true);
  }

  it('reject → no friendship, no re-processing, re-send allowed later', async () => {
    try {
      await rejectFlow();
    } catch (err) {
      console.log(`::error::FRN T2 FAIL: ${(err as Error).message?.slice(0, 300)}`);
      throw err;
    }
    console.log('::notice::FRN T2 PASS — reject flow verified');
  });

  async function rejectFlow() {
    const C = await registerAccount('C');
    const D = await registerAccount('D');

    const send = await call('C sends request', 'post', '/api/v1/contacts/requests', {
      token: C.token,
      body: { userId: D.id },
      ok: [201],
    });
    const requestId: string = send.body.id;
    expect(send.status).toBe(201);

    const rej = await call('D rejects', 'post', `/api/v1/contacts/requests/${requestId}/reject`, {
      token: D.token,
      ok: [201],
    });
    expect(rej.status).toBe(201);

    // No friendship was created
    const cD = await call('contacts D', 'get', '/api/v1/contacts', { token: D.token, ok: [200] });
    expect((cD.body.items as any[]).some((c) => c.id === C.id)).toBe(false);

    // Re-processing refused
    const rej2 = await call('double reject', 'post', `/api/v1/contacts/requests/${requestId}/reject`, {
      token: D.token,
      ok: [409],
    });
    expect(rej2.status).toBe(409);
    const accLate = await call('accept after reject', 'post', `/api/v1/contacts/requests/${requestId}/accept`, {
      token: D.token,
      ok: [409],
    });
    expect(accLate.status).toBe(409);

    // C may re-send later — the REJECTED row resets to PENDING (no 500)
    const resend = await call('C re-sends', 'post', '/api/v1/contacts/requests', {
      token: C.token,
      body: { userId: D.id },
      ok: [201],
    });
    expect(resend.status).toBe(201);
    expect(resend.body.status).toBe('PENDING');
    expect(resend.body.id).toBe(requestId);
  }

  it('sent-requests endpoint lists outgoing pending requests', async () => {
    try {
      await sentFlow();
    } catch (err) {
      console.log(`::error::FRN T3 FAIL: ${(err as Error).message?.slice(0, 300)}`);
      throw err;
    }
    console.log('::notice::FRN T3 PASS — sent endpoint verified');
  });

  /**
   * The Android app keeps users signed in by refreshing the 15-minute access
   * token with the 7-day refresh token. When that endpoint answers 401 the app
   * (correctly) signs the user out — which is the "session expired" the user
   * reported. This proves the endpoint itself with two real accounts.
   */
  it('refresh keeps a real account signed in (and rejects wrong tokens)', async () => {
    try {
      await refreshFlow();
    } catch (err) {
      // Re-throwing loses the reason ("thrown: undefined" from jest-circus),
      // so turn the cause into an assertion that prints it.
      const reason = `T4 refresh flow failed: ${(err as Error)?.message ?? String(err)}`;
      console.log(`::error::FRN ${reason.slice(0, 280)}`);
      expect(reason).toBe('T4 refresh flow ok');
    }
    console.log('::notice::FRN T4 PASS — token refresh verified');
  });

  async function refreshFlow() {
    const G = await registerAccount('G');
    if (!G.refreshToken) throw new Error('register returned no refreshToken');

    // 1. The refresh token really refreshes.
    const refreshed = await call('refresh G', 'post', '/api/v1/auth/refresh', {
      body: { refreshToken: G.refreshToken },
      ok: [200, 201],
    });
    if (refreshed.status >= 300) {
      throw new Error(
        `POST /auth/refresh answered HTTP ${refreshed.status}: ` +
          JSON.stringify(refreshed.body ?? {}).slice(0, 200),
      );
    }
    const newAccess: string = refreshed.body.accessToken;
    const newRefresh: string = refreshed.body.refreshToken;
    if (!newAccess) throw new Error(`refresh returned no accessToken: ${JSON.stringify(refreshed.body)}`);
    if (!newRefresh) throw new Error('refresh returned no refreshToken (rotation)');
    // NOTE: JWTs signed with an identical payload inside the same second are
    // byte-identical (iat has 1s resolution), so "different string" is NOT a
    // valid expectation — what must hold is that the token is accepted.

    // 2. The refreshed access token is accepted by a protected route.
    const me = await call('users/me with refreshed token', 'get', '/api/v1/users/me', {
      token: newAccess,
      ok: [200],
    });
    eq('refreshed token identity', me.body.id, G.id);

    // 3. The rotated refresh token still works; the old one keeps working too
    //    (stateless JWTs), so a crash mid-rotation cannot lock the user out.
    const again = await call('refresh G (rotated)', 'post', '/api/v1/auth/refresh', {
      body: { refreshToken: newRefresh },
      ok: [200, 201],
    });
    if (!again.body.accessToken) throw new Error('second refresh returned no accessToken');

    // 4. Garbage and an ACCESS token must both be rejected (type claim guard).
    const garbage = await call('refresh garbage', 'post', '/api/v1/auth/refresh', {
      body: { refreshToken: 'not-a-jwt' },
      ok: [400, 401],
    });
    // 400 = rejected by the DTO, 401 = rejected by the token check. Both are
    // definitive rejections (the app signs out on either), 2xx never is.
    if (garbage.status !== 400 && garbage.status !== 401) {
      throw new Error(`garbage refresh answered HTTP ${garbage.status}`);
    }

    const wrongType = await call('refresh with access token', 'post', '/api/v1/auth/refresh', {
      body: { refreshToken: G.token },
      ok: [400, 401],
    });
    if (wrongType.status !== 400 && wrongType.status !== 401) {
      throw new Error(`access-token refresh answered HTTP ${wrongType.status}`);
    }
  }

  async function sentFlow() {
    const E = await registerAccount('E');
    const F = await registerAccount('F');

    const send = await call('E sends request', 'post', '/api/v1/contacts/requests', {
      token: E.token,
      body: { userId: F.id },
      ok: [201],
    });
    const requestId: string = send.body.id;

    const sent = await call('E sent list', 'get', '/api/v1/contacts/requests/sent', {
      token: E.token,
      ok: [200],
    });
    expect(
      (sent.body as any[]).some((r) => r.id === requestId && r.receiver.id === F.id),
    ).toBe(true);
  }
});
