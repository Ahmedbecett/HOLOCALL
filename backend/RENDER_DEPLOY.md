# Render Free deployment notes

The current no-billing profile is documented in [`../ZERO_COST_MVP.md`](../ZERO_COST_MVP.md). Keep the Render service on its free plan and set `ENABLE_FIREBASE_ADMIN=false` (also set in `render.yaml`). In this mode the Nest API can run without Google service-account credentials or Render OIDC. Firebase Storage operations return 503 and server-side FCM delivery is skipped; there is no persistent media storage in this profile.

Render Free services spin down after 15 minutes without inbound traffic, and the first request after sleep can take about a minute to wake. Render documents 750 free instance hours per workspace per month. Review current limits before launch: https://render.com/docs/free. Do not enable Cloud Run, Blaze, Render Pro, or usage-metered storage unless you have deliberately chosen to accept those billing requirements.

## Environment variables

Set actual values in Render's dashboard, not in Git:

- `DATABASE_URL`: existing Neon connection string.
- `JWT_SECRET` and `JWT_REFRESH_SECRET`: independent high-entropy secrets.
- `ENABLE_FIREBASE_ADMIN=false`.
- Redis connection settings if queues are needed; `localhost` is not a production Redis endpoint.
- CORS origins and TURN settings only when actually configured.

If later upgrading to Render Pro and enabling Firebase Admin, use Render OIDC/WIF instead of a JSON private key. Then configure `GCP_WORKLOAD_IDENTITY_PROVIDER` and, when service-account impersonation is used, `GCP_SERVICE_ACCOUNT_EMAIL`; Render manages the ADC credential file. Keep `ENABLE_FIREBASE_ADMIN=false` unless those credentials and Firebase bucket/IAM permissions are verified.

## Database safety gate

There is currently no `prisma/migrations` directory. Do not use `db push`, `migrate reset`, or the seed script on the existing Neon database. First inspect the target database and agree on how its current schema/data relates to `prisma/schema.prisma`; then create and review an initial migration against a disposable database, back up production, and apply only the reviewed migration.

## Feature gates

- Google-only sign-in and Brevo delivery are not implemented.
- Storage uploads and server FCM are intentionally unavailable when `ENABLE_FIREBASE_ADMIN=false`.
- Avatar reconstruction remains a placeholder.
- TURN and real two-device calls require separate deployment/testing.
