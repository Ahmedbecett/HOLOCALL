# HOLOCALL

> **See the person. Feel the presence.**

A next-generation social communication platform featuring realistic 3D digital human avatars. When you call someone on HOLOCALL, their photorealistic 3D avatar appears on your screen — with lip sync, facial expressions, body animations, and presence — as if they're standing in front of you.

---

## 🏗️ Architecture Overview

```
HOLOCALL/
├── android/                  # Android Application (Kotlin + Jetpack Compose)
│   ├── app/                  # Main application module
│   ├── core/
│   │   ├── core-network/     # Retrofit API client, interceptors
│   │   ├── core-database/    # Room local database, DAOs
│   │   ├── core-design/      # Design system (theme, components, colors)
│   │   └── core-common/      # Shared utilities and extensions
│   ├── feature/
│   │   ├── feature-auth/     # Login, Register, Welcome
│   │   ├── feature-home/     # Home screen, navigation
│   │   ├── feature-contacts/ # Contacts, friend requests
│   │   ├── feature-calls/    # Call UI, incoming call, WebRTC
│   │   ├── feature-messages/ # Chat, conversations
│   │   ├── feature-profile/  # User profile, avatar preview
│   │   └── feature-settings/ # App settings
│   └── avatar-sdk/           # Avatar rendering engine integration
│
├── backend/                  # Backend Server (Node.js + TypeScript + NestJS)
│   ├── src/
│   │   ├── auth/             # Authentication (JWT, Argon2id)
│   │   ├── users/            # User management
│   │   ├── profiles/         # User profiles & privacy
│   │   ├── contacts/         # Contacts & friendships
│   │   ├── avatars/          # Avatar management & reconstruction
│   │   ├── calls/            # Call session management
│   │   ├── messages/         # Messaging system
│   │   ├── notifications/    # Push notifications (FCM)
│   │   ├── reports/          # Content reporting
│   │   ├── storage/          # S3-compatible object storage
│   │   ├── signaling/        # WebSocket WebRTC signaling
│   │   ├── admin/            # Admin dashboard API
│   │   ├── health/           # Health check endpoint
│   │   └── common/           # Shared services (Prisma, filters, etc.)
│   └── prisma/               # Database schema & migrations
│
└── unity-avatar/             # Unity 3D Avatar Engine
    └── Assets/
        ├── Scripts/
        │   ├── Core/         # Engine controller, model loader
        │   ├── Facial/       # Lip sync, expressions, blinking
        │   └── Rendering/    # Quality manager, camera, animations
        ├── Models/           # GLB avatar models
        ├── Materials/        # PBR materials (skin, hair, clothing)
        ├── Animations/       # Body animation clips
        └── Plugins/          # Android native plugins
```

## 🎯 Key Features

### ✅ Implemented in this release (see documentation/PRODUCT_SPEC.md)
- **Avatar customization API + UI**: clothing & appearance, standing pose, background scene (`PATCH /avatars/me/customization` + `AvatarCustomizationScreen`).
- **Incoming-call push end-to-end**: `POST /calls` → `INCOMING_CALL` (DB + FCM via ADC, no JSON key) → full-screen call screen; `MISSED_CALL` on reject/cancel.
- **Device registration**: `PUT /devices` stores FCM tokens; Android registers automatically on token refresh.
- **Hard consent gate**: avatar jobs require `consentConfirmed=true`; impersonation reports + real blocking (`POST /reports/users/:id/block`).
- **Privacy hardening**: GLB/preview signed URLs owner-only; peer avatar is friends-only with `aiGenerated` provenance flag; user lookups strip consent/keys.
- **Authenticated signaling**: JWT handshake + call-room participation checks on `/signaling`.
- **Security fixes**: refresh-token rotation without caller-supplied userId; presigned uploads namespaced per user; CI schema sync fixed.

### 🧑 Digital Human Avatars
- Photorealistic 3D avatars generated from user photos (with consent)
- Full facial expressions with blendshapes (smile, blink, surprise, etc.)
- Real-time lip sync from audio input
- Body animations (idle, breathing, gestures)
- Three quality levels: Low, Medium, High
- Camera angle control and view mode switching

### 📞 Holographic Calls
- WebRTC-based real-time calling (audio/video/hologram)
- 3D avatar appears during calls with full presence
- Lip sync synchronized with the caller's voice
- Camera angle changes during the call
- Background customization
- Works even on poor connections (audio fallback)

### 💬 Messaging
- Text, image, file, and voice message support
- Read receipts (configurable)
- End-to-end privacy

### 🔒 Security & Privacy
- Argon2id password hashing
- JWT authentication with refresh tokens
- Rate limiting and abuse protection
- User consent for avatar creation
- Content reporting and moderation
- Account deletion with data cleanup

### 🌍 Internationalization
- Arabic, English, French support
- Full RTL layout support
- Region-aware formatting

## 🛠️ Tech Stack

| Layer | Technology |
|-------|-----------|
| **Android App** | Kotlin, Jetpack Compose, MVVM, Hilt, Room, Retrofit |
| **Backend** | Node.js, TypeScript, NestJS, Prisma, PostgreSQL, Redis |
| **Avatar Engine** | Unity 3D, URP, GLB/GLTF, Blendshapes |
| **Calling** | WebRTC, Socket.IO, Firebase Cloud Messaging |
| **Storage** | S3-compatible (Supabase Storage — free, no card; R2/MinIO compatible) |
| **API Docs** | OpenAPI/Swagger |

## 📋 Prerequisites

### Backend
- Node.js 18+
- PostgreSQL 15+
- Redis 7+
- S3-compatible storage

### Android
- Android Studio Hedgehog+
- JDK 17
- Android SDK 34
- Min SDK 26 (Android 8.0)

### Unity Avatar Engine
- Unity 2022.3 LTS
- Universal Render Pipeline (URP)
- Android Build Support module

## 🚀 Quick Start

### Backend
```bash
cd backend
cp .env.example .env
# Edit .env with your configuration
npm install
npx prisma generate
npx prisma migrate dev
npm run start:dev
```

### Android
```bash
cd android
./gradlew assembleDebug
```

## 📊 Database Schema

The backend uses PostgreSQL with Prisma ORM. Key tables:
- `users` — User accounts
- `profiles` — User profile data
- `avatars` — 3D avatar data and processing status
- `avatar_jobs` — Avatar reconstruction job tracking
- `friendships` — Friend relationships
- `calls` / `call_sessions` — Call records and WebRTC sessions
- `conversations` / `messages` — Messaging
- `notifications` — Push notification records
- `reports` / `blocks` — Moderation

See `backend/prisma/schema.prisma` for the complete schema.

## 🔌 API Endpoints

All endpoints are prefixed with `/api/v1/`. Full documentation available at `/api/docs` (Swagger).

| Method | Endpoint | Description |
|--------|----------|-------------|
| POST | `/auth/register` | Register new user |
| POST | `/auth/login` | Login |
| GET | `/users/me` | Get current user |
| GET | `/contacts` | Get contacts list |
| POST | `/contacts/requests` | Send friend request |
| POST | `/avatars/jobs` | Create avatar reconstruction job |
| POST | `/calls` | Initiate a call |
| GET | `/conversations` | Get conversations |
| POST | `/conversations/:id/messages` | Send message |
| GET | `/notifications` | Get notifications |
| POST | `/reports` | Submit a report |

## 📜 License

Proprietary — All rights reserved.

---

*HOLOCALL v1.0 — Project Master Specification*

---

## 🩺 Live API Smoke (CI)

Every PR runs `api-smoke` — READ-ONLY probes against production (no DB writes, no secrets):

| Probe | Expectation |
|---|---|
| `GET /api/ping` | 200 — pure-Node bisection function |
| `GET /api/v1/health` | 200 — honest `healthy`/`degraded` + coarse DB error class |
| `POST /api/v1/auth/login` (random creds) | 401 — DB lookup + JWT pipeline alive |
| `GET /api/v1/ice-servers` (no auth) | 401 — JWT guard alive |
| Legacy Render REST host | documented (idle/sleeping) |

Results are surfaced as GitHub check annotations. This workflow exists because
v1.3.0 shipped with login silently broken (app pointed at the retired Render
REST host) and the Vercel Nest function hung on a guarded Prisma connect —
neither visible until live probes ran.

> Probe deployment note: re-run marker 034758
