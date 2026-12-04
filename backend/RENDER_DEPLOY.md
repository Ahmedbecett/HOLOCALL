# Render deployment checklist

The repository-root `render.yaml` defines a Docker web service with `rootDir: backend`, a Docker context of `.`, and `/api/v1/health` as the health-check path. It declares secret values with `sync: false`; enter them in Render's dashboard, not in Git.

## What changed in this release (deploy order matters)

1. **Apply one additive SQL change to Neon BEFORE deploying this build**:
   `psql "$DATABASE_URL" -f backend/prisma/sql/0001_avatar_customization.sql`
   (adds `avatars.customization JSONB DEFAULT '{}'` — idempotent, instant, zero downtime).
2. FCM push now runs through `firebase-admin` with Application Default Credentials.
   On Render (no ADC) delivery is skipped silently; on Cloud Run with the
   `holocall-runtime` identity it works without any JSON key.
3. New endpoints: `PUT /devices`, `GET /devices/me`, `DELETE /devices/:deviceId`,
   `PATCH /avatars/me/customization`, `GET /users/:id/avatar`.
4. `POST /auth/refresh` now REQUIRES the refresh token itself (the old
   caller-provided `userId` path was removed — it was an account-takeover hole).
   Clients must send `{ "refreshToken": "..." }`.
5. `/signaling` sockets now require a valid access token in the handshake
   (`socket.io` `auth: { token: "<accessToken>" }`) and rooms are call-ID
   participation-checked.

## Before creating the service

1. Create a Neon PostgreSQL database and keep its connection strings private. Do not run `db push` against an existing database.
2. Create an Upstash **Redis** database (not Upstash Box). Set the TLS Redis host, port, username, and password in Render. The app speaks the plain Redis TCP protocol (Bull/ioredis) — the REST variables (`UPSTASH_REDIS_REST_*`) are NOT used and can be omitted.
3. **Object storage — Supabase Storage (free tier, no card required):**
   - Create a free Supabase project, then **Storage → New bucket** named `holocall-assets` and keep it **Private** (all downloads go through short-lived signed URLs).
   - Open **Storage → S3 Access → Generate key** and copy the Access Key, Secret, and the project Region.
   - Set in Render: `S3_ENDPOINT=https://<project-ref>.supabase.co/storage/v1/s3`, `S3_REGION=<region>`, `S3_ACCESS_KEY=<key>`, `S3_SECRET_KEY=<secret>`, `S3_BUCKET=holocall-assets`.
   - The S3 client is configured with `forcePathStyle: true` (required by Supabase; also compatible with Cloudflare R2 / MinIO if you ever switch).
   - Free-tier limits: 1 GB storage, 5 GB egress, 50 MB max upload — matches the API's avatar upload cap exactly.
   - (Alternative: Cloudflare R2 also works with the same variable names; it requires a billing account to activate, which is why Supabase is the default.)
4. Generate independent, high-entropy `JWT_SECRET` and `JWT_REFRESH_SECRET` values. Set `CORS_ORIGINS` to the actual client origin(s).
5. Set the `DATABASE_URL`, Redis, Supabase S3, and JWT values in Render's environment-variable dashboard. Add FCM and TURN values only after their providers and integrations are configured.

## Database safety gate

There is currently no `prisma/migrations` directory. Consequently there is no reviewed migration history to apply with `prisma migrate deploy`. Do not use `prisma db push`, `prisma migrate reset`, or the seed script on an existing Neon database. First inspect the target database and agree on how its current schema/data relates to `prisma/schema.prisma`; then create and review an initial migration against a disposable database, back up production, and apply only the reviewed migration.

## Current feature gates

- FCM environment variables are declared, but push delivery is still marked TODO in the notification service.
- The built-in avatar provider now generates a personalized low-poly GLB locally (skin weights, inverse-bind matrices, idle clip, colors and proportions); optional Gemini photo analysis only selects safe appearance presets. It is not photorealistic face reconstruction. A likeness-grade model still needs a separately configured and device-tested reconstruction service; no such provider credentials are committed.
- TURN configuration is exposed, but deployment and two-device call testing are required before claiming reliable real-world calls.
- Run a production dependency audit and resolve the current advisories before public launch.

A successful image build or Render health check is not evidence that migrations, push, avatar reconstruction, uploads, or calls work. Test each against real configured services before announcing it as complete.
