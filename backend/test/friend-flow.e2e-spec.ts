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
 */
import { Test, TestingModule } from '@nestjs/testing';
import { INestApplication, ValidationPipe } from '@nestjs/common';
import * as request from 'supertest';
import { AppModule } from '../src/app.module';

const rnd = () => Math.random().toString(36).slice(2, 8);

async function registerAccount(app: INestApplication) {
  const r = rnd();
  const dto = {
    username: `fr_a_${r}`.slice(0, 30),
    email: `fr-a-${r}@test.holocall.app`,
    password: 'TestPass123',
    displayName: `Friend Test ${r}`,
  };
  const res = await request(app.getHttpServer())
    .post('/api/v1/auth/register')
    .send(dto)
    .expect((res) => {
      if (res.status !== 201 && res.status !== 200) {
        throw new Error(`register failed: HTTP ${res.status} ${JSON.stringify(res.body)}`);
      }
    });
  const body = res.body;
  const token =
    body.accessToken || body.access_token || body.data?.accessToken || body.tokens?.accessToken;
  if (!token) {
    throw new Error(`register response missing token: ${JSON.stringify(body).slice(0, 400)}`);
  }
  // Register returns tokens only — fetch the profile for the user id.
  const me = await request(app.getHttpServer())
    .get('/api/v1/users/me')
    .set(auth(token))
    .expect(200);
  const id = me.body.id;
  if (!id) {
    throw new Error(`users/me missing id: ${JSON.stringify(me.body).slice(0, 300)}`);
  }
  return { id, token, username: dto.username as string };
}

const auth = (token: string) => ({ Authorization: `Bearer ${token}` });

describe('Friend request system (e2e, two real accounts)', () => {
  let app: INestApplication;

  beforeAll(async () => {
    const moduleFixture: TestingModule = await Test.createTestingModule({
      imports: [AppModule],
    }).compile();

    app = moduleFixture.createNestApplication();
    app.setGlobalPrefix('api/v1');
    app.useGlobalPipes(new ValidationPipe({ whitelist: true }));
    await app.init();
  });

  afterAll(async () => {
    await app.close();
  });

  it('send → direction-aware search → accept → contacts → chat (full accept flow)', async () => {
    const A = await registerAccount(app);
    const B = await registerAccount(app);

    // 1) A searches B → no relationship yet
    const search0 = await request(app.getHttpServer())
      .get(`/api/v1/users/search?q=${B.username}`)
      .set(auth(A.token))
      .expect(200);
    const hit0 = (search0.body as any[]).find((u) => u.id === B.id);
    expect(hit0).toBeTruthy();
    expect(hit0.friendshipStatus).toBe('NONE');

    // 2) A sends the friend request
    const sendRes = await request(app.getHttpServer())
      .post('/api/v1/contacts/requests')
      .set(auth(A.token))
      .send({ userId: B.id })
      .expect(201);
    expect(sendRes.body.status).toBe('PENDING');
    expect(sendRes.body.requesterId).toBe(A.id);
    expect(sendRes.body.receiverId).toBe(B.id);

    // 3) Direction-aware search: A sees PENDING_SENT, B sees PENDING_RECEIVED + request id
    const searchA = await request(app.getHttpServer())
      .get(`/api/v1/users/search?q=${B.username}`)
      .set(auth(A.token))
      .expect(200);
    const hitA = (searchA.body as any[]).find((u) => u.id === B.id);
    expect(hitA.friendshipStatus).toBe('PENDING_SENT');

    const searchB = await request(app.getHttpServer())
      .get(`/api/v1/users/search?q=${A.username}`)
      .set(auth(B.token))
      .expect(200);
    const hitB = (searchB.body as any[]).find((u) => u.id === A.id);
    expect(hitB.friendshipStatus).toBe('PENDING_RECEIVED');
    expect(hitB.friendshipRequestId).toBe(sendRes.body.id);

    // 4) Server-side guards: duplicate send → 409, self-send → 400
    await request(app.getHttpServer())
      .post('/api/v1/contacts/requests')
      .set(auth(A.token))
      .send({ userId: B.id })
      .expect(409);
    await request(app.getHttpServer())
      .post('/api/v1/contacts/requests')
      .set(auth(A.token))
      .send({ userId: A.id })
      .expect(400);

    // 5) B's incoming requests list contains A
    const incoming = await request(app.getHttpServer())
      .get('/api/v1/contacts/requests')
      .set(auth(B.token))
      .expect(200);
    expect(
      (incoming.body as any[]).some((r) => r.id === sendRes.body.id && r.requester.id === A.id),
    ).toBe(true);

    // 6) B accepts (the ONLY party allowed — server checks receiverId)
    const acceptRes = await request(app.getHttpServer())
      .post(`/api/v1/contacts/requests/${sendRes.body.id}/accept`)
      .set(auth(B.token))
      .expect(201);
    expect(acceptRes.body.status).toBe('ACCEPTED');

    // 7) Double-accept is refused (no re-processing)
    await request(app.getHttpServer())
      .post(`/api/v1/contacts/requests/${sendRes.body.id}/accept`)
      .set(auth(B.token))
      .expect(409);

    // 8) The requester CANNOT accept their own request
    await request(app.getHttpServer())
      .post(`/api/v1/contacts/requests/${sendRes.body.id}/accept`)
      .set(auth(A.token))
      .expect((res) => {
        if (res.status < 400) {
          throw new Error(`requester accept must fail, got HTTP ${res.status}`);
        }
      });

    // 9) BOTH sides now see each other in contacts
    const contactsA = await request(app.getHttpServer())
      .get('/api/v1/contacts')
      .set(auth(A.token))
      .expect(200);
    expect((contactsA.body.items as any[]).some((c) => c.id === B.id)).toBe(true);

    const contactsB = await request(app.getHttpServer())
      .get('/api/v1/contacts')
      .set(auth(B.token))
      .expect(200);
    expect((contactsB.body.items as any[]).some((c) => c.id === A.id)).toBe(true);

    // 10) Chat: A opens a DIRECT conversation with B and sends a message
    const conv = await request(app.getHttpServer())
      .post('/api/v1/conversations')
      .set(auth(A.token))
      .send({ otherUserId: B.id })
      .expect((res) => {
        if (res.status !== 201 && res.status !== 200) {
          throw new Error(`conversation create failed: HTTP ${res.status} ${JSON.stringify(res.body)}`);
        }
      });
    const conversationId = conv.body.id;

    const msg = await request(app.getHttpServer())
      .post(`/api/v1/conversations/${conversationId}/messages`)
      .set(auth(A.token))
      .send({ content: 'hello from A', messageType: 'TEXT' })
      .expect((res) => {
        if (res.status !== 201 && res.status !== 200) {
          throw new Error(`message send failed: HTTP ${res.status} ${JSON.stringify(res.body)}`);
        }
      });
    expect(msg.body.content).toBe('hello from A');

    // B reads the conversation messages
    const msgs = await request(app.getHttpServer())
      .get(`/api/v1/conversations/${conversationId}/messages`)
      .set(auth(B.token))
      .expect(200);
    expect((msgs.body as any[]).some((m) => m.content === 'hello from A')).toBe(true);
  });

  it('reject → no friendship, no re-processing, re-send allowed later', async () => {
    const C = await registerAccount(app);
    const D = await registerAccount(app);

    const sendRes = await request(app.getHttpServer())
      .post('/api/v1/contacts/requests')
      .set(auth(C.token))
      .send({ userId: D.id })
      .expect(201);

    // D rejects
    await request(app.getHttpServer())
      .post(`/api/v1/contacts/requests/${sendRes.body.id}/reject`)
      .set(auth(D.token))
      .expect(201);

    // No friendship was created
    const contactsD = await request(app.getHttpServer())
      .get('/api/v1/contacts')
      .set(auth(D.token))
      .expect(200);
    expect((contactsD.body.items as any[]).some((c) => c.id === C.id)).toBe(false);

    // Rejecting again (or accepting a rejected request) → 409
    await request(app.getHttpServer())
      .post(`/api/v1/contacts/requests/${sendRes.body.id}/reject`)
      .set(auth(D.token))
      .expect(409);
    await request(app.getHttpServer())
      .post(`/api/v1/contacts/requests/${sendRes.body.id}/accept`)
      .set(auth(D.token))
      .expect(409);

    // C may re-send later — the REJECTED row resets to PENDING (no 500)
    const resend = await request(app.getHttpServer())
      .post('/api/v1/contacts/requests')
      .set(auth(C.token))
      .send({ userId: D.id })
      .expect(201);
    expect(resend.body.status).toBe('PENDING');
    expect(resend.body.id).toBe(sendRes.body.id);
  });

  it('sent-requests endpoint lists outgoing pending requests', async () => {
    const E = await registerAccount(app);
    const F = await registerAccount(app);

    const sendRes = await request(app.getHttpServer())
      .post('/api/v1/contacts/requests')
      .set(auth(E.token))
      .send({ userId: F.id })
      .expect(201);

    const sent = await request(app.getHttpServer())
      .get('/api/v1/contacts/requests/sent')
      .set(auth(E.token))
      .expect(200);
    expect(
      (sent.body as any[]).some(
        (r) => r.id === sendRes.body.id && r.receiver.id === F.id,
      ),
    ).toBe(true);
  });
});
