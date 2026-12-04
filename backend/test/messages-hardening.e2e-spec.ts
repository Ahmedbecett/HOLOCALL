/**
 * MESSAGES — hardening e2e (real HTTP, real Postgres, two accounts).
 *
 * These are the defects a point-by-point audit found in the chat backend; each
 * one now has a test that fails if the guard is removed:
 *
 *  1. `page`/`limit` arrive as strings. `limit=abc` used to reach Prisma as NaN
 *     (HTTP 500) and `limit=100000` used to pull the whole conversation.
 *  2. A read receipt could mark a message from a DIFFERENT conversation
 *     (`PUT /conversations/A/messages/<idOfB>/read` was accepted).
 *  3. Message bodies had no size limit.
 *  4. Non-UUID path params reached Prisma instead of being rejected with 400.
 *  5. Reactions are a toggle and survive a repeated tap.
 */
/* eslint-disable @typescript-eslint/no-explicit-any */
import { Test, TestingModule } from '@nestjs/testing';
import { INestApplication, ValidationPipe } from '@nestjs/common';
import * as request from 'supertest';
import { AppModule } from '../src/app.module';

type Res = { status: number; body: any };

const rnd = () => Math.random().toString(36).slice(2, 8);
const auth = (token: string) => ({ Authorization: `Bearer ${token}` });

let APP: INestApplication;

async function call(
  label: string,
  method: 'get' | 'post' | 'put',
  path: string,
  opts: { token?: string; body?: any; ok: number[] },
): Promise<Res> {
  let req = request(APP.getHttpServer())[method](path);
  if (opts.token) req = req.set(auth(opts.token));
  if (opts.body !== undefined) req = req.send(opts.body);
  const res: Res = await req;
  if (!opts.ok.includes(res.status)) {
    console.log(
      `::error::MSG ${label} UNEXPECTED HTTP ${res.status} body=${JSON.stringify(res.body || {}).slice(0, 240)}`,
    );
  }
  return res;
}

async function account(label: string) {
  const r = rnd();
  const dto = {
    username: `mh_${label}_${r}`.slice(0, 30),
    email: `mh-${label}-${r}@test.holocall.app`,
    password: 'TestPass123',
    displayName: `Message Test ${label} ${r}`,
  };
  const reg = await call(`register ${dto.username}`, 'post', '/api/v1/auth/register', {
    body: dto,
    ok: [201],
  });
  if (reg.status !== 201) throw new Error(`register failed: HTTP ${reg.status}`);
  const me = await call(`me ${label}`, 'get', '/api/v1/users/me', {
    token: reg.body.accessToken,
    ok: [200],
  });
  return { id: me.body.id as string, token: reg.body.accessToken as string };
}

jest.setTimeout(180000);

describe('Messages hardening (e2e)', () => {
  beforeAll(async () => {
    const moduleFixture: TestingModule = await Test.createTestingModule({
      imports: [AppModule],
    }).compile();
    APP = moduleFixture.createNestApplication();
    APP.setGlobalPrefix('api/v1');
    APP.useGlobalPipes(new ValidationPipe({ whitelist: true }));
    await APP.init();
    console.log('::notice::MSG app booted for messages-hardening e2e');
  }, 120000);

  afterAll(async () => {
    if (APP) await APP.close();
  });

  it('bounds pagination, scopes read receipts, caps bodies and rejects junk ids', async () => {
    const A = await account('a');
    const B = await account('b');
    const C = await account('c');

    // ---- conversation A↔B, one message --------------------------------
    const conv = await call('create A-B', 'post', '/api/v1/conversations', {
      token: A.token,
      body: { otherUserId: B.id },
      ok: [201, 200],
    });
    expect([200, 201]).toContain(conv.status);
    const convId: string = conv.body.id;
    expect(typeof convId).toBe('string');

    const sent = await call('send', 'post', `/api/v1/conversations/${convId}/messages`, {
      token: A.token,
      body: { messageType: 'TEXT', content: 'hello' },
      ok: [201],
    });
    expect(sent.status).toBe(201);
    const messageId: string = sent.body.id;

    // ---- 1. pagination is parsed and clamped --------------------------
    const junk = await call('limit=abc', 'get', `/api/v1/conversations/${convId}/messages?limit=abc`, {
      token: A.token,
      ok: [200],
    });
    expect(junk.status).toBe(200);

    const huge = await call(
      'limit=100000',
      'get',
      `/api/v1/conversations/${convId}/messages?limit=100000&page=-4`,
      { token: A.token, ok: [200] },
    );
    expect(huge.status).toBe(200);
    expect(huge.body.meta.limit).toBeLessThanOrEqual(100);
    expect(huge.body.meta.page).toBeGreaterThanOrEqual(1);

    // ---- 2. a read receipt cannot cross conversations -----------------
    const conv2 = await call('create A-C', 'post', '/api/v1/conversations', {
      token: A.token,
      body: { otherUserId: C.id },
      ok: [200, 201],
    });
    const otherConvId: string = conv2.body.id;
    if (otherConvId && otherConvId !== convId) {
      const crossed = await call(
        'read across conversations',
        'post',
        `/api/v1/conversations/${otherConvId}/messages/${messageId}/read`,
        { token: A.token, ok: [404, 403] },
      );
      expect([404, 403]).toContain(crossed.status);
    }

    // ---- 3. an oversized body is rejected -----------------------------
    const tooLong = await call(
      'oversized body',
      'post',
      `/api/v1/conversations/${convId}/messages`,
      { token: A.token, body: { messageType: 'TEXT', content: 'x'.repeat(8001) }, ok: [400] },
    );
    expect(tooLong.status).toBe(400);

    // ---- 4. junk path params are 400, not a Prisma crash --------------
    const junkId = await call('junk conversation id', 'get', '/api/v1/conversations/not-a-uuid/messages', {
      token: A.token,
      ok: [400],
    });
    expect(junkId.status).toBe(400);

    // ---- 5. nicknames ---------------------------------------------------
    const setNick = await call('nickname set', 'put', `/api/v1/conversations/${convId}/nicknames`, {
      token: A.token,
      body: { targetUserId: B.id, nickname: 'أبو محمد' },
      ok: [200],
    });
    expect(setNick.status).toBe(200);
    expect(setNick.body.nickname).toBe('أبو محمد');

    const list = await call('nicknames list', 'get', `/api/v1/conversations/${convId}/nicknames`, {
      token: A.token,
      ok: [200],
    });
    expect((list.body.nicknames || {})[B.id]).toBe('أبو محمد');

    // The nickname is per-viewer: B still sees A under A's real name.
    const otherView = await call('nicknames other viewer', 'get', `/api/v1/conversations/${convId}/nicknames`, {
      token: B.token,
      ok: [200],
    });
    expect((otherView.body.nicknames || {})[A.id]).toBeUndefined();

    // Self-nickname and outsiders are rejected.
    const selfNick = await call('own nickname', 'put', `/api/v1/conversations/${convId}/nicknames`, {
      token: A.token,
      body: { targetUserId: A.id, nickname: 'me' },
      ok: [400],
    });
    expect(selfNick.status).toBe(400);
    const outsiderNick = await call(
      'nickname outsider',
      'put',
      `/api/v1/conversations/${convId}/nicknames`,
      { token: A.token, body: { targetUserId: C.id, nickname: 'ghost' }, ok: [404, 403] },
    );
    expect([404, 403]).toContain(outsiderNick.status);

    // Clearing works and the conversation list carries the nickname.
    const cleared = await call('nickname clear', 'put', `/api/v1/conversations/${convId}/nicknames`, {
      token: A.token,
      body: { targetUserId: B.id, nickname: '   ' },
      ok: [200],
    });
    expect(cleared.body.nickname).toBeNull();

    const reset = await call('nickname again', 'put', `/api/v1/conversations/${convId}/nicknames`, {
      token: A.token,
      body: { targetUserId: B.id, nickname: 'Bebo' },
      ok: [200],
    });
    expect(reset.body.nickname).toBe('Bebo');
    const convs = await call('conversations list', 'get', '/api/v1/conversations', {
      token: A.token,
      ok: [200],
    });
    const row = (Array.isArray(convs.body) ? convs.body : []).find((c: any) => c.id === convId);
    expect((row?.nicknames || {})[B.id]).toBe('Bebo');

    // ---- 6. reactions toggle ------------------------------------------
    const path = `/api/v1/conversations/${convId}/messages/${messageId}/react`;
    const first = await call('react on', 'post', path, {
      token: B.token,
      body: { emoji: '❤️' },
      ok: [200, 201],
    });
    expect((first.body.reactions || {})[B.id]).toBe('❤️');
    const second = await call('react off', 'post', path, {
      token: B.token,
      body: { emoji: '❤️' },
      ok: [200, 201],
    });
    expect((second.body.reactions || {})[B.id]).toBeUndefined();
  });
});
