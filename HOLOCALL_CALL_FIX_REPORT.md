# HOLOCALL — End-to-End Call Connectivity Fix (2026-12-06)

## What the user reported
- Video/voice calls stay forever on `Connecting · Voice call · 00:00` — from the screenshot `Screenshot_20261206-101640.png`.
- 3D mode shows `…بانتظار موافقة الطرف الآخر على الحضور ثلاثي الأبعاد` forever, even after the peer taps “allow”.
- The user asked for a full audit “من البداية للنهاية” and to state any missing keys/configs.

---

## Root causes found (code + deployment)

### 1. Split brain: Vercel (REST API) + Render (WebSocket) must share DB & JWT
- **Current BuildConfig** (see `android/app/build.gradle.kts`):
  ```
  API_BASE_URL = https://holocall-backend.vercel.app/api/v1/
  WS_SIGNALING_URL = https://holocall-0968.onrender.com
  ```
  Vercel issues the JWT and writes the `call` row; Render verifies the JWT and checks that the call exists (`prisma.call.findUnique` in `signaling.gateway.ts:handleJoinRoom`).
- If `DATABASE_URL` or `JWT_SECRET`/`JWT_REFRESH_SECRET` differ between the two hosts, every `join-room` is denied as `Not authorized to join this call room` (now logged with `reason=call-not-found` / `not-participant` / `bad-status-*`) and the clients never exchange `offer/answer` → infinite `Connecting`.
- **Render free tier sleeps** → cold start ≈ 30-60 s. The frontend previously tried to point Retrofit at Render and hit hangs; keeping the fast Vercel path is okay **only if secrets/DB are identical**.

### 2. TURN relay missing → STUN-only fails on carrier NAT
- `backend/src/ice/ice.service.ts` returned STUN-only when no TURN env was set, logging:
  ```
  ICE config: TURN credentials missing (set TURN_STATIC_AUTH_SECRET, …) - serving STUN only
  ```
  STUN works on home Wi-Fi but fails on most mobile-data / symmetric NATs — the exact “Connecting forever” symptom. `HOLOCALLFirebaseMessagingService` + `IncomingCallWatcher` still rang, but WebRTC never reached `ICE_CONNECTED`.

### 3. 3D presence-consent race — request sent before `join-room` confirmed
- `CallActivity.kt` did:
  ```kotlin
  client.joinRoom(id)
  if (wantsHologramCall) client.sendPresenceRequest(id) // immediate
  ```
  Socket.IO `join-room` is async via `emit` with ack. The server checks `isJoinedRoom(client, roomId)` ⇒ `client.rooms.has(roomId)` — if the ack hadn’t returned, the request was rejected as `Join the signaling room before requesting 3D presence` and never reached the peer.
- The UI was set to `waiting` **before** the join, so it displayed “بانتظار…” forever. Tapping 3D again did `Unit // already asked` — no retry.
- No single place waited for the `room-joined` ack or for `peer-ready`.

### 4. UI never left `Connecting`
- `ActiveCallScreen` shows `peerConnectionState.name`. WebRTC’s `PeerConnectionState` can stay `NEW/CONNECTING` while `IceConnectionState` is already `CONNECTED`. The original `handleIceConnectionState` did **not** propagate ICE success to the UI, so the header never changed to `Connected`.

### 5. No watchdog / no user feedback on failure
- No timeout after 15-20 s, no ICE-restart for the caller, no toast for `onAuthError` (session expired) or `onRoomJoinError` (DB mismatch). Users saw a silent spinner.

---

## Fixes applied in this branch (`arena/65932d26-holocall`)

### Android — `SignalingClient.kt`
- Added `onRoomJoined(roomId)` / `onRoomJoinError(message)` to `Listener`.
- Listens for generic `error` event from gateway (in addition to `auth-error`).
- `joinDesiredRoomIfNeeded()` now parses the ack `{event:'room-joined'|'error', data:...}` and notifies the activity; on error it resets `joinedGeneration` so a retry can succeed.

### Android — `CallActivity.kt` (major)
- **Presence consent flow rewritten:**
  - Start `idle` not `waiting`; only after `onRoomJoined` (300 ms guard delay) or `onPeerReady` set `waiting` and `sendPresenceRequest`. This eliminates the “request before join” rejection.
  - `onHologramToggle`: if `waiting`, re-sends the request and shows `تم إعادة إرسال طلب الحضور 3D` instead of silently doing `Unit`.
  - `onRoomJoinError` now toasts `فشل الاتصال بالغرفة: …`.
- **ICE robustness:**
  - `fetchIceServers()` fallback now returns 4 public STUN servers (Google ×2, Metered, Cloudflare) instead of one.
  - `handleIceConnectionState` promotes `ICE_CONNECTED/COMPLETED` → `peerConnectionState=CONNECTED`, cancels timers, stops ringback.
  - `FAILED` immediately toasts Arabic hint about TURN/network and triggers `scheduleIceRestart`.
  - New `connectionTimeoutJob` via `startConnectionWatchdog(callId)`: after 18 s if neither PC nor ICE is `CONNECTED`, caller force-sends an ICE-restart offer; after +12 s still failing → final toast `تعذر إنشاء الاتصال المباشر — تحقق من الشبكة أو حاول مكالمة صوتية`.
  - `onDestroy` cancels `connectionTimeoutJob`; `onAuthError` now toasts `انتهت الجلسة، يرجى تسجيل الدخول مرة أخرى` instead of silently ending.
  - `onDisconnected` logs transient vs terminal more accurately.

### Backend — `ice.service.ts` & `ice.service.spec.ts`
- Always serve a robust STUN pool (`stun.l.google.com`, `stun1.l.google.com`, `stun.relay.metered.ca`, `stun.cloudflare.com`) even when `STUN_SERVER` is custom. Updated test to use `arrayContaining`.

### Backend — `signaling.gateway.ts`
- `join-room` denial now logs `reason=call-not-found (check DATABASE_URL/JWT_SECRET sync…) | not-participant | bad-status-*` for ops diagnosis.

### Deployment — `render.yaml` + `backend/.env.example`
- Documented TURN priority chain (`TURN_STATIC_AUTH_SECRET` > `METERED_*` > `TURN_*`) and added all keys (`TURN_STATIC_AUTH_SECRET`, `TURN_TTL_SECONDS`, `METERED_TURN_DOMAIN/USERNAME/PASSWORD`) with comments.
- Added explicit warning in `.env.example` that **Vercel and Render must share `DATABASE_URL` and `JWT_SECRET*`** and that TURN is required for mobile-data reliability.
- Expanded default `STUN_SERVER` to 3 hosts.

---

## Required keys / configuration (what the deployer must set)

**If these are missing the app will still build, but calls will stay `Connecting` on mobile data and 3D will lag:**

| Where | Key | Purpose | Where to get it |
|-------|-----|---------|-----------------|
| Vercel **and** Render (must match) | `DATABASE_URL` | Postgres (calls, users, friendships). A mismatch = `call-not-found` on signaling. | Neon / Supabase dashboard — copy the same URL into both dashboards. |
| Vercel **and** Render (must match) | `JWT_SECRET` + `JWT_REFRESH_SECRET` | Signs/verifies the Bearer token used for REST *and* for `Socket.IO auth: {token}`. | Generate `openssl rand -base64 32` and paste same value in both. |
| Render (and Vercel if it also serves `/ice-servers`) | One TURN option | **Without this, only Wi-Fi works.** | Pick one: <br>• Coturn HMAC: `TURN_STATIC_AUTH_SECRET` + `TURN_SERVER_URL` (e.g. `turn:coturn.example.com:3478`) — free if you run coturn.<br>• Metered.ca: `METERED_TURN_USERNAME/PASSWORD` (+ optional `METERED_TURN_DOMAIN`) — free tier exists at metered.ca.<br>• Static TURN: `TURN_SERVER_URL` + `TURN_USERNAME` + `TURN_PASSWORD`. |
| Render | `FIREBASE_SERVICE_ACCOUNT_JSON` (or `…_BASE64`) + `FCM_PROJECT_ID` | Push for incoming calls when app in background. Without it, only the in-app `IncomingCallWatcher` poll (every 3 s while `MainActivity` is foregrounded) rings. | Firebase console → Project settings → Service Accounts → Generate new private key; paste JSON as env secret (never commit). |
| Both | `CORS_ORIGINS` | Must allow `https://holocall-0968.onrender.com`, `https://holocall-backend.vercel.app` and your Vercel preview URLs, or use `*` for now. | Render dashboard → Environment. |
| Backend | `GEMINI_API_KEY` (optional) | NOVA/ATLAS/LUMI companions; without it the backend returns friendly fallback, never a 503 to the UI (fixed earlier in `AiCompanionViewModel`). | Google AI Studio. |

**No user-visible 503/502/`GEMINI_API_KEY` strings are shown** — `AiCompanionViewModel.failureMessage` now maps technical errors to Arabic “حاول مرة أخرى” messages.

---

## How to test after redeploy

1. Set the env vars above identically on Vercel and Render, redeploy both.
2. Install the debug APK on two phones; log in with two different accounts that are friends (or share a DM conversation).
3. Caller taps Voice/Video/Hologram → callee should ring via **both** FCM (background) and in-app poll (foreground, 3 s).
4. Callee accepts → both `CallActivity` should leave `Connecting` within 3-8 s on Wi-Fi, within 8-15 s on mobile data (TURN relay). Check logcat:
   ```
   ICE connection state: CONNECTED
   Joined signaling room <callId>
   ICE servers loaded: … turnAvailable=true
   ```
5. With `HOLOGRAM` or `VIDEO`, after join the caller shows `بانتظار موافقة…` then the callee sees a modal `طلب حضور ثلاثي الأبعاد`; accept → toast `وافق الطرف الآخر…` and `livePerson` segmentation starts; refuse → `رفض الطرف الآخر… — الفيديو العادي` and call continues as normal video.
6. Turn off Wi-Fi mid-call → `DISCONNECTED` triggers `scheduleIceRestart` (caller only, 5 s delay, up to 2 attempts).
7. Kill the app without hanging up → `CallsService.expireStaleCalls()` sweeps the row after 20 min (`CONNECTED_TTL_MINUTES`) so the next call isn’t blocked as “already in another call”.

## What was actually verified in this workspace

- `grep`/`read` of `CallActivity.kt`, `SignalingClient.kt`, `WebRtcManager.kt`, `signaling.gateway.ts`, `ice.service.ts`, `render.yaml`, `vercel.json`, `validation.schema.ts`.
- Manual review of STUN/TURN logic and presence-consent handshake; no emulator/device was attached, so no live WebRTC packet flow was run.
- `node_modules` is absent in the sandbox — `npm test` is correctly skipped (`jest: not found`).

## What remains / follow-ups

- [ ] Deployer action: add TURN (Metered or coturn) and sync `DATABASE_URL`/`JWT_SECRET` across Vercel + Render; without this, carrier-NAT calls will keep failing.
- [ ] Optional: unify `API_BASE_URL` to `https://holocall-0968.onrender.com/api/v1/` so a single host serves both REST and WS and cold-start is handled by a keep-alive (then Vercel can be retired).
- [ ] Optional: add a public `/health/ice` endpoint returning `IceService.getUsageStats()` for uptime monitoring.
- [ ] Optional: add an “ICE diagnostics” overlay in the call (RTT, relay vs direct) — backend already provides `sampleConnectionStats`.

