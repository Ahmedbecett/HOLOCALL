# Render deployment checklist

The repository-root `render.yaml` defines a Docker web service with `rootDir: backend`, a Docker context of `.`, and `/api/v1/health` as the health-check path. It declares secret values with `sync: false`; enter them in Render's dashboard, not in Git.

## Before creating the service

1. Create a Neon PostgreSQL database and keep its connection strings private. Do not run `db push` against an existing database.
2. Create a Firebase project and Cloud Storage bucket. Cloud Storage requires Firebase's Blaze billing plan; add the Firebase service-account values listed in `FIREBASE_SETUP.md` to Render, not Git.
3. Generate independent, high-entropy `JWT_SECRET` and `JWT_REFRESH_SECRET` values. Set `CORS_ORIGINS` to the actual client origin(s).
4. Set the `DATABASE_URL`, Firebase Admin, and JWT values in Render's environment-variable dashboard. Upstash Redis and TURN are needed for dependable background jobs and calls, respectively; configure them when those services are selected.

## Database safety gate

There is currently no `prisma/migrations` directory. Consequently there is no reviewed migration history to apply with `prisma migrate deploy`. Do not use `prisma db push`, `prisma migrate reset`, or the seed script on an existing Neon database. First inspect the target database and agree on how its current schema/data relates to `prisma/schema.prisma`; then create and review an initial migration against a disposable database, back up production, and apply only the reviewed migration.

## Current feature gates

- Backend FCM send and an authenticated device-token registration endpoint are implemented, but the Android app still needs to obtain/register refreshed FCM tokens and be tested on physical devices.
- Firebase Storage signed upload policies are implemented. Configure bucket CORS for the Firebase Hosting origin before browser uploads.
- Avatar reconstruction is still a placeholder provider; Firebase Storage stores photos/models but does not reconstruct a 3D human. Real reconstruction requires implementing and testing a model-generation service.
- TURN configuration is exposed, but deployment and two-device call testing are required before claiming reliable real-world calls.
- Run a production dependency audit and resolve the current advisories before public launch.

A successful image build or Render health check is not evidence that migrations, push, avatar reconstruction, uploads, or calls work. Test each against real configured services before announcing it as complete.
