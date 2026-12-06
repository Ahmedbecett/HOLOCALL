/**
 * HOLOCALL Live — custom Next server.
 *
 * Next handles pages + the REST API; this same HTTP server also hosts the
 * WebSocket signaling endpoint (/ws) used by real WebRTC calls and by live
 * presence ("is typing", ring events). One port, so every deployment target
 * (and the sandbox preview proxy) reaches both.
 *
 * Security: the socket must present a valid access JWT (?token=…). The server
 * verifies it with the same JWT_SECRET as the API, then checks in PostgreSQL
 * that the user is the caller or receiver of the call room before relaying
 * anything. Room state is in-memory (a single Node process), and a socket may
 * only ever reach sockets in its own authorized room.
 */
const { createServer } = require('http');
const { parse } = require('url');
const next = require('next');
const { WebSocketServer } = require('ws');
const { jwtVerify } = require('jose');
const { Pool } = require('pg');

const dev = process.env.NODE_ENV !== 'production';
const port = Number(process.env.PORT || 3010);
const hostname = process.env.HOSTNAME || '0.0.0.0';

const app = next({ dev, hostname, port });
const handle = app.getRequestHandler();

let pool = null;
function db() {
  if (pool) return pool;
  const connectionString = process.env.DATABASE_URL || process.env.POSTGRES_URL || '';
  pool = new Pool({
    connectionString,
    max: 3,
    ssl: /sslmode=disable|host=\/|localhost|127\.0\.0\.1/.test(connectionString)
      ? undefined
      : { rejectUnauthorized: false },
  });
  pool.on('error', () => {});
  return pool;
}

/** Live socket registry: roomId → Set<{ws, userId}>. */
const rooms = new Map();
const heartbeat = new WeakMap();

function join(roomId, ws, userId) {
  if (!rooms.has(roomId)) rooms.set(roomId, new Set());
  rooms.get(roomId).add({ ws, userId });
  ws.rooms = ws.rooms || new Set();
  ws.rooms.add(roomId);
  broadcast(roomId, { t: 'peer-joined', userId, peers: peersOf(roomId) }, ws);
}

function peersOf(roomId) {
  const set = rooms.get(roomId);
  if (!set) return [];
  return [...set].map((p) => p.userId);
}

function leaveAll(ws) {
  if (!ws.rooms) return;
  for (const roomId of ws.rooms) {
    const set = rooms.get(roomId);
    if (!set) continue;
    for (const peer of [...set]) if (peer.ws === ws) set.delete(peer);
    if (set.size === 0) rooms.delete(roomId);
    broadcast(roomId, { t: 'peer-left', userId: ws.userId });
  }
  ws.rooms.clear();
}

function broadcast(roomId, payload, except) {
  const set = rooms.get(roomId);
  if (!set) return;
  const data = JSON.stringify(payload);
  for (const peer of set) {
    if (peer.ws === except) continue;
    if (peer.ws.readyState === 1) {
      try {
        peer.ws.send(data);
      } catch {
        /* peer vanished */
      }
    }
  }
}

// Postgres rejects a malformed uuid with 22P02 instead of returning no rows,
// so shape-check first: a junk room id must look like "not yours", not crash.
const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

async function canJoinCall(userId, callId) {
  if (!UUID_RE.test(callId)) return false;
  const res = await db().query(
    `SELECT 1 FROM calls WHERE id = $1 AND (caller_id = $2 OR receiver_id = $2) LIMIT 1`,
    [callId, userId],
  );
  return res.rowCount > 0;
}

async function verifyToken(token) {
  if (!token) return null;
  try {
    const secret = new TextEncoder().encode(process.env.JWT_SECRET || '');
    const { payload } = await jwtVerify(token, secret, { audience: 'holocall-app', issuer: 'holocall' });
    if (payload.type !== 'access') return null;
    return { id: String(payload.id), username: String(payload.username || '') };
  } catch {
    return null;
  }
}

app.prepare().then(() => {
  const server = createServer((req, res) => {
    // Tiny liveness endpoint for the platform proxied preview.
    if (req.url === '/healthz') {
      res.writeHead(200, { 'content-type': 'application/json' });
      res.end(JSON.stringify({ ok: true, uptime: process.uptime(), rooms: rooms.size }));
      return;
    }
    handle(req, res, parse(req.url, true));
  });

  const wss = new WebSocketServer({ noServer: true });

  server.on('upgrade', async (req, socket, head) => {
    const { pathname, query } = parse(req.url, true);
    if (pathname !== '/ws') {
      socket.destroy();
      return;
    }
    const user = await verifyToken(query.token);
    if (!user) {
      socket.write('HTTP/1.1 401 Unauthorized\r\n\r\n');
      socket.destroy();
      return;
    }
    wss.handleUpgrade(req, socket, head, (ws) => {
      ws.userId = user.id;
      ws.rooms = new Set();
      wss.emit('connection', ws, req);
      heartbeat.set(ws, true);
      ws.on('pong', () => heartbeat.set(ws, true));
    });
  });

  wss.on('connection', (ws) => {
    const alive = setInterval(() => {
      if (heartbeat.get(ws) === false) {
        try {
          ws.terminate();
        } catch {}
        return;
      }
      heartbeat.set(ws, false);
      try {
        ws.ping();
      } catch {}
    }, 25_000);

    ws.on('message', async (raw) => {
      let msg;
      try {
        msg = JSON.parse(String(raw));
      } catch {
        return;
      }
      if (!msg || typeof msg.t !== 'string') return;

      if (msg.t === 'ping') {
        ws.send(JSON.stringify({ t: 'pong', at: Date.now() }));
        return;
      }

      if (msg.t === 'join') {
        const roomId = String(msg.room || '');
        if (!roomId) return;
        try {
          if (!(await canJoinCall(ws.userId, roomId))) {
            ws.send(JSON.stringify({ t: 'error', code: 'ROOM_FORBIDDEN', room: roomId }));
            return;
          }
        } catch {
          ws.send(JSON.stringify({ t: 'error', code: 'ROOM_CHECK_FAILED', room: roomId }));
          return;
        }
        join(roomId, ws, ws.userId);
        ws.send(JSON.stringify({ t: 'joined', room: roomId, peers: peersOf(roomId) }));
        return;
      }

      if (msg.t === 'leave') {
        const roomId = String(msg.room || '');
        const set = rooms.get(roomId);
        if (set) {
          for (const peer of [...set]) if (peer.ws === ws) set.delete(peer);
          if (set.size === 0) rooms.delete(roomId);
          ws.rooms.delete(roomId);
          broadcast(roomId, { t: 'peer-left', userId: ws.userId });
        }
        return;
      }

      // Relay-only message types (SDP / ICE / presence control).
      const relayable = new Set(['offer', 'answer', 'ice', 'hangup', 'accept', 'reject', 'presence']);
      if (!relayable.has(msg.t)) return;
      const roomId = String(msg.room || '');
      if (!ws.rooms || !ws.rooms.has(roomId)) {
        ws.send(JSON.stringify({ t: 'error', code: 'NOT_IN_ROOM', room: roomId }));
        return;
      }
      broadcast(roomId, { ...msg, from: ws.userId }, ws);
    });

    ws.on('close', () => {
      clearInterval(alive);
      leaveAll(ws);
    });
    ws.on('error', () => leaveAll(ws));
  });

  server.listen(port, hostname, () => {
    console.log(`[holocall-live] ready on http://${hostname}:${port} (ws: /ws)`);
  });

  const shutdown = () => {
    try {
      wss.close();
      server.close();
      db().end().catch(() => {});
    } finally {
      process.exit(0);
    }
  };
  process.on('SIGTERM', shutdown);
  process.on('SIGINT', shutdown);
});
