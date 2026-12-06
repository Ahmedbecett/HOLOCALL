#!/usr/bin/env node
/**
 * End-to-end proof that HOLOCALL Live actually works — not a mock test.
 *
 * Creates two real accounts, befriends them, opens a conversation, exchanges
 * messages, runs a full call state machine (RINGING → CONNECTED → ENDED) and a
 * rejected call, checks presence/AI/ICE endpoints, then asserts every result.
 *
 * Usage: BASE=http://127.0.0.1:3010 node scripts/e2e.mjs
 */

const BASE = process.env.BASE || 'http://127.0.0.1:3010';
const stamp = Date.now().toString(36);
let pass = 0;
let fail = 0;

function ok(name, condition, detail = '') {
  if (condition) {
    pass++;
    console.log(`  ✅ ${name}`);
  } else {
    fail++;
    console.log(`  ❌ ${name} ${detail}`);
  }
}

async function call(path, { method = 'GET', token, body } = {}) {
  const res = await fetch(BASE + path, {
    method,
    headers: {
      ...(token ? { authorization: `Bearer ${token}` } : {}),
      ...(body ? { 'content-type': 'application/json' } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
  });
  let data = null;
  try {
    data = await res.json();
  } catch {
    data = null;
  }
  return { status: res.status, data };
}

async function main() {
  console.log(`\nHOLOCALL Live E2E → ${BASE}\n`);

  console.log('1) System');
  const health = await call('/api/health');
  ok('health responds 200', health.status === 200);
  ok('database connected', health.data?.database === 'connected', JSON.stringify(health.data));
  ok('jwt configured', health.data?.jwt === 'configured');

  console.log('\n2) Registration (Argon2id + JWT)');
  const alice = await call('/api/auth/register', {
    method: 'POST',
    body: { username: `alice_${stamp}`, email: `alice.${stamp}@holocall.app`, password: 'SecureP@ss123', displayName: 'أليس' },
  });
  const bob = await call('/api/auth/register', {
    method: 'POST',
    body: { username: `bob_${stamp}`, email: `bob.${stamp}@holocall.app`, password: 'SecureP@ss123', displayName: 'بوب' },
  });
  ok('alice registered', alice.status === 201 && !!alice.data?.accessToken, JSON.stringify(alice.data));
  ok('bob registered', bob.status === 201 && !!bob.data?.accessToken, JSON.stringify(bob.data));
  ok('tokens are JWTs', (alice.data?.accessToken || '').split('.').length === 3);

  const weak = await call('/api/auth/register', {
    method: 'POST',
    body: { username: `weak_${stamp}`, email: `weak.${stamp}@holocall.app`, password: 'weakpass' },
  });
  ok('weak password rejected with a clear code', weak.status === 400 && weak.data?.error?.code === 'WEAK_PASSWORD', JSON.stringify(weak.data));

  const dupe = await call('/api/auth/register', {
    method: 'POST',
    body: { username: `alice_${stamp}`, email: `other.${stamp}@holocall.app`, password: 'SecureP@ss123' },
  });
  ok('duplicate username rejected 409', dupe.status === 409, JSON.stringify(dupe.data));

  const login = await call('/api/auth/login', {
    method: 'POST',
    body: { email: `alice.${stamp}@holocall.app`, password: 'SecureP@ss123' },
  });
  ok('login works', login.status === 200 && !!login.data?.accessToken);

  const badLogin = await call('/api/auth/login', {
    method: 'POST',
    body: { email: `alice.${stamp}@holocall.app`, password: 'WrongP@ss123' },
  });
  ok('wrong password → 401', badLogin.status === 401);

  const A = login.data.accessToken;
  const B = bob.data.accessToken;
  const bobId = bob.data.user.id;
  const aliceId = login.data.user.id;

  const noAuth = await call('/api/me');
  ok('/api/me without token → 401', noAuth.status === 401);

  const refresh = await call('/api/auth/refresh', { method: 'POST', body: { refreshToken: login.data.refreshToken } });
  ok('refresh issues new access token', refresh.status === 200 && !!refresh.data?.accessToken);

  console.log('\n3) Profile & presence');
  const meA = await call('/api/me', { token: A });
  ok('me returns the user + counts', meA.status === 200 && meA.data?.user?.id === aliceId && typeof meA.data?.counts?.friends === 'number');
  const patch = await call('/api/me', { method: 'PATCH', token: A, body: { bio: 'مرحبًا من الاختبار', privacySettings: { showOnline: false } } });
  ok('profile patch accepted', patch.status === 200);
  const meAfter = await call('/api/me', { token: A });
  ok('bio persisted', meAfter.data?.user?.bio === 'مرحبًا من الاختبار');
  ok('privacy persisted', meAfter.data?.user?.privacySettings?.showOnline === false);

  const hb = await call('/api/presence', { method: 'POST', token: B, body: { online: true } });
  ok('heartbeat accepted', hb.status === 200 && hb.data?.online === true);

  console.log('\n4) Discovery & friendship');
  const search = await call(`/api/contacts/search?q=bob_${stamp}`, { token: A });
  ok('search finds bob', search.status === 200 && search.data?.results?.some((r) => r.id === bobId), JSON.stringify(search.data));

  const req = await call('/api/contacts', { method: 'POST', token: A, body: { userId: bobId } });
  ok('friend request sent', req.status === 201 && req.data?.status === 'PENDING');

  const pending = await call('/api/contacts', { token: B });
  const friendshipId = pending.data?.pending?.[0]?.friendshipId;
  ok('bob sees the pending request', !!friendshipId, JSON.stringify(pending.data));

  const accept = await call('/api/contacts', { method: 'POST', token: B, body: { action: 'accept', friendshipId } });
  ok('bob accepts', accept.status === 200 && accept.data?.status === 'ACCEPTED');

  const contacts = await call('/api/contacts', { token: A });
  ok('alice sees bob as a contact', contacts.data?.contacts?.some((c) => c.id === bobId));

  console.log('\n5) Conversations & messages');
  const conv = await call('/api/conversations', { method: 'POST', token: A, body: { userId: bobId } });
  ok('conversation opened', (conv.status === 200 || conv.status === 201) && !!conv.data?.conversationId, JSON.stringify(conv.data));
  const convId = conv.data.conversationId;

  const sent = await call(`/api/conversations/${convId}`, { method: 'POST', token: A, body: { content: 'أهلًا بوب 👋', type: 'TEXT' } });
  ok('message sent', sent.status === 201 && sent.data?.message?.content === 'أهلًا بوب 👋', JSON.stringify(sent.data));

  const listB = await call(`/api/conversations/${convId}`, { token: B });
  ok('bob receives the message', listB.data?.messages?.some((m) => m.content === 'أهلًا بوب 👋'));
  ok('bob sees unread count in his list', (await call('/api/conversations', { token: B })).data?.conversations?.[0]?.unread >= 0);

  const read = await call(`/api/conversations/${convId}`, { method: 'PATCH', token: B, body: { action: 'read' } });
  ok('read receipt marked', read.status === 200 && read.data?.marked >= 1, JSON.stringify(read.data));

  const allB = await call(`/api/conversations/${convId}`, { token: B });
  ok('readAt set for the message', allB.data?.messages?.some((m) => m.readAt), JSON.stringify(allB.data?.messages?.[0]));

  const empty = await call(`/api/conversations/${convId}`, { method: 'POST', token: B, body: { content: '   ', type: 'TEXT' } });
  ok('empty message rejected', empty.status === 400);

  console.log('\n6) Calls — full state machine');
  const call1 = await call('/api/calls', { method: 'POST', token: A, body: { receiverId: bobId, callType: 'HOLOGRAM' } });
  ok('call created as RINGING', call1.status === 201 && call1.data?.status === 'RINGING', JSON.stringify(call1.data));
  const callId = call1.data?.callId;

  const incoming = await call('/api/calls/incoming', { token: B });
  ok('bob is rung by /calls/incoming', incoming.data?.call?.callId === callId, JSON.stringify(incoming.data));

  const stateCaller = await call(`/api/calls/${callId}`, { token: A });
  ok('caller sees RINGING state', stateCaller.data?.call?.status === 'RINGING' && stateCaller.data?.call?.isCaller === true);

  const acceptCall = await call(`/api/calls/${callId}`, { method: 'POST', token: B, body: { action: 'accept' } });
  ok('receiver accepts → CONNECTED', acceptCall.data?.status === 'CONNECTED', JSON.stringify(acceptCall.data));

  const stateAfter = await call(`/api/calls/${callId}`, { token: A });
  ok('caller sees CONNECTED', stateAfter.data?.call?.status === 'CONNECTED' && !!stateAfter.data?.call?.answeredAt);

  const endCall = await call(`/api/calls/${callId}`, { method: 'POST', token: A, body: { action: 'end' } });
  ok('call ends', endCall.data?.status === 'ENDED');

  const call2 = await call('/api/calls', { method: 'POST', token: B, body: { receiverId: aliceId, callType: 'AUDIO' } });
  const reject = await call(`/api/calls/${call2.data.callId}`, { method: 'POST', token: A, body: { action: 'reject' } });
  ok('rejected call → REJECTED', reject.data?.status === 'REJECTED', JSON.stringify(reject.data));

  const history = await call('/api/calls', { token: A });
  ok('history lists both calls', history.data?.calls?.length >= 2, JSON.stringify(history.data?.calls?.map((c) => c.status)));
  ok('history has direction', history.data?.calls?.every((c) => ['incoming', 'outgoing'].includes(c.direction)));

  const stranger = await call('/api/auth/register', {
    method: 'POST',
    body: { username: `stranger_${stamp}`, email: `stranger.${stamp}@holocall.app`, password: 'SecureP@ss123' },
  });
  const strangerCall = await call('/api/calls', {
    method: 'POST',
    token: stranger.data.accessToken,
    body: { receiverId: aliceId, callType: 'VIDEO' },
  });
  ok('non-friend cannot call → 403', strangerCall.status === 403, JSON.stringify(strangerCall.data));

  const foreign = await call(`/api/calls/${callId}`, { token: stranger.data.accessToken });
  ok('cannot read someone else\'s call', foreign.status === 404 || foreign.status === 403);

  const self = await call('/api/calls', { method: 'POST', token: A, body: { receiverId: aliceId, callType: 'AUDIO' } });
  ok('cannot call yourself', self.status === 400);

  console.log('\n7) ICE, AI, stats');
  const ice = await call('/api/ice', { token: A });
  ok('ICE servers returned', ice.status === 200 && Array.isArray(ice.data?.iceServers) && ice.data.iceServers.length >= 1);
  ok('TURN availability reported honestly', typeof ice.data?.turnAvailable === 'boolean');

  const ai = await call('/api/ai/chat', {
    method: 'POST',
    token: A,
    body: { personaId: 'nova', messages: [{ role: 'user', text: 'مرحبا، من أنت؟' }], language: 'ar' },
  });
  ok('AI companion replies', ai.status === 200 && typeof ai.data?.reply === 'string' && ai.data.reply.length > 5, JSON.stringify(ai.data));
  ok('AI provider labelled honestly', ['gemini', 'local-demo', 'local-fallback'].includes(ai.data?.provider));

  const atlas = await call('/api/ai/chat', {
    method: 'POST',
    token: A,
    body: { personaId: 'atlas', messages: [{ role: 'user', text: 'اشرح لي WebRTC' }], language: 'ar' },
  });
  ok('ATLAS answers a technical question', atlas.status === 200 && atlas.data?.personaName === 'ATLAS');

  const stats = await call('/api/stats', { token: A });
  ok('stats returns real totals', stats.status === 200 && stats.data?.totals?.calls >= 2, JSON.stringify(stats.data?.totals));

  console.log('\n8) WebSocket signaling');
  await testSocket(A, bobId, convId);

  console.log('\n9) Serverless signaling relay (/api/signal — Vercel path)');
  await testRelay(A, B, callId);

  console.log(`\n${fail === 0 ? '🎉 ALL PASSED' : '⚠️  FAILURES'} — ${pass} passed, ${fail} failed\n`);
  process.exit(fail === 0 ? 0 : 1);
}

async function testRelay(tokenA, tokenB, callId) {
  const noAuth = await call(`/api/signal?room=${callId}`);
  ok('relay rejects an unauthenticated poll', noAuth.status === 401, String(noAuth.status));

  const badRoom = await call('/api/signal?room=not-a-uuid', { token: tokenA });
  ok('relay rejects a malformed room id', badRoom.status === 400, String(badRoom.status));

  const offer = await call('/api/signal', {
    method: 'POST',
    token: tokenA,
    body: { room: callId, type: 'offer', payload: { sdp: { type: 'offer', sdp: 'v=0 e2e' } } },
  });
  ok('relay accepts an SDP offer from a call participant', offer.status === 202, String(offer.status));

  const peerView = await call(`/api/signal?room=${callId}&after=0`, { token: tokenB });
  const frames = peerView.data?.messages || [];
  ok(
    'the peer receives the offer through the relay',
    frames.some((f) => f.type === 'offer' && f.payload?.sdp?.sdp === 'v=0 e2e'),
    JSON.stringify(frames),
  );
  ok('the relay reports the peer as present', (peerView.data?.peers || []).includes(
    (await call('/api/me', { token: tokenA })).data?.user?.id,
  ));

  const ack = await call('/api/signal', {
    method: 'POST',
    token: tokenB,
    body: { room: callId, type: 'answer', payload: { sdp: { type: 'answer', sdp: 'v=0 ack' } } },
  });
  const callerView = await call(`/api/signal?room=${callId}&after=0`, { token: tokenA });
  ok('answer travels back to the caller', ack.status === 202 && (callerView.data?.messages || []).some((f) => f.type === 'answer'));

  const junk = await call('/api/signal', {
    method: 'POST',
    token: tokenA,
    body: { room: callId, type: 'evil-broadcast', payload: {} },
  });
  ok('relay refuses an unknown frame type', junk.status === 400, String(junk.status));

  const leave = await call(`/api/signal?room=${callId}`, { method: 'DELETE', token: tokenA });
  ok('relay accepts a presence leave', leave.status === 204, String(leave.status));
}

async function testSocket(token, bobId, convId) {
  // Prefer the `ws` package (Node); fall back to the global WebSocket.
  const { default: WebSocketImpl } = await import('ws');
  const wsUrl = BASE.replace('http', 'ws') + `/ws?token=${token}`;
  const ws = new WebSocketImpl(wsUrl);
  const received = [];
  const done = new Promise((resolve) => {
    const timer = setTimeout(() => resolve('timeout'), 6000);
    ws.addEventListener('open', () => ws.send(JSON.stringify({ t: 'ping' })));
    ws.addEventListener('message', (event) => {
      const raw = event.data;
      const msg = JSON.parse(String(raw));
      received.push(msg.t);
      if (msg.t === 'pong') {
        // 1) bogus room must be refused, 2) no free-text relay outside a room
        ws.send(JSON.stringify({ t: 'join', room: '00000000-0000-0000-0000-000000000000' }));
      }
      if (msg.t === 'error' && msg.code === 'ROOM_FORBIDDEN') {
        clearTimeout(timer);
        resolve('ok');
      }
    });
    ws.addEventListener('error', () => {
      clearTimeout(timer);
      resolve('error');
    });
  });
  const result = await done;
  try {
    ws.close();
  } catch {}
  ok('websocket accepts a valid token and answers ping', received.includes('pong'), received.join(','));
  ok('websocket refuses a call room the user is not part of', result === 'ok', result);

  const unauth = new WebSocketImpl(BASE.replace('http', 'ws') + '/ws?token=invalid');
  const rejected = await new Promise((resolve) => {
    const timer = setTimeout(() => resolve(false), 4000);
    unauth.addEventListener('error', () => {
      clearTimeout(timer);
      resolve(true);
    });
    unauth.addEventListener('close', () => {
      clearTimeout(timer);
      resolve(true);
    });
  });
  ok('websocket rejects an invalid token', rejected);
}

main().catch((e) => {
  console.error('E2E crashed:', e);
  process.exit(1);
});
