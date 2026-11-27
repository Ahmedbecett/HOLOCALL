# Render deployment notes (optional alternative)

The active keyless deployment recommendation is Cloud Run; see [`../CLOUD_RUN_DEPLOY.md`](../CLOUD_RUN_DEPLOY.md). The Docker service in the repository's `render.yaml` is retained only as an optional Render path.

Render's managed Google Cloud OIDC/WIF integration requires a Pro workspace or higher. If using that integration, configure `GCP_WORKLOAD_IDENTITY_PROVIDER` in Render and let Render set `GOOGLE_APPLICATION_CREDENTIALS` automatically. Do not manually set the latter. The application uses Firebase Admin ADC, so it no longer accepts or requires `FIREBASE_CLIENT_EMAIL` or `FIREBASE_PRIVATE_KEY`.

For Render, make sure the service has a configured OIDC identity before deploying this ADC-based application. A Hobby/free service without managed OIDC will not have Google credentials and Firebase Storage/FCM operations will fail. Do not work around organization policy by creating or storing a long-lived service-account key.

## Required service configuration

- `DATABASE_URL`: existing Neon connection string; keep it secret.
- `JWT_SECRET` and `JWT_REFRESH_SECRET`: separate high-entropy secrets.
- `FIREBASE_PROJECT_ID` and `FIREBASE_STORAGE_BUCKET`: exact project and bucket values.
- `GCP_WORKLOAD_IDENTITY_PROVIDER`: full Google Workload Identity Provider resource name. Render's OIDC integration creates the ADC credential file and sets `GOOGLE_APPLICATION_CREDENTIALS` automatically.
- `GCP_SERVICE_ACCOUNT_EMAIL` (optional): set this when using service-account impersonation, especially because signed Storage URLs require `iam.serviceAccounts.signBlob`.
- Redis connection settings for Bull queues and TURN settings for reliable calls, if those features are enabled.

## Database safety gate

There is currently no `prisma/migrations` directory. Do not use `db push`, `migrate reset`, or the seed script on the existing Neon database. First inspect the target database and agree on how its current schema/data relates to `prisma/schema.prisma`; then create and review an initial migration against a disposable database, back up production, and apply only the reviewed migration.

## Current feature gates

- Firebase Admin initialization now uses ADC. Device token registration and FCM send still require an Android client to obtain/register refreshed tokens and a real device test.
- Signed Storage upload/read links also require IAM `signBlob` permission for the workload identity; test this in the target runtime.
- Avatar reconstruction remains a placeholder; Storage does not reconstruct 3D models.
- TURN configuration and real two-device call behavior require separate deployment/testing.
- Google-only OAuth and Brevo email sending remain unimplemented.
