# Deploy HOLOCALL backend on Cloud Run (keyless Firebase Admin)

This deployment keeps Neon as the database and uses a Cloud Run service identity for Firebase Admin ADC. No Firebase service-account private key is created or stored. Firebase Storage still requires the Firebase Blaze billing plan; Cloud Run is usage-billed and a free allowance may apply, so configure budget alerts.

## 1. Prepare Google Cloud

Use the Firebase project configured for HOLOCALL and verify its project ID and exact Storage bucket name. Enable Cloud Run, Cloud Build, Artifact Registry, IAM Service Account Credentials, Cloud Storage, and Firebase Cloud Messaging APIs as needed by your project. The project must have billing enabled for Firebase Storage and Cloud Run.

Create a dedicated runtime service account (no key). Attach it to the Cloud Run service as its service identity. Grant only:

- `roles/storage.objectAdmin` on the HOLOCALL bucket (not project-wide if bucket-level access is sufficient).
- `roles/firebasecloudmessaging.admin` on the project for sending FCM messages.
- URL signing also needs `iam.serviceAccounts.signBlob` for the identity to sign as itself. A narrow custom role with only this permission is preferable if organization policy permits; otherwise grant `roles/iam.serviceAccountTokenCreator` on that same service account to itself. Do not grant broad Owner/Editor roles.

Signed POST policies and signed read URLs use IAM `signBlob` with ADC credentials that have no local private key. Enable the IAM Service Account Credentials API and verify signing permissions before production testing.

## 2. Deploy the container

The backend Dockerfile uses Node 20 and runs `npm run build`, which generates Prisma Client and compiles NestJS. From the repository root, on a machine with the Google Cloud CLI installed and authorized for deployment, build/deploy the backend source:

```sh
gcloud config set project YOUR_GCP_PROJECT_ID
gcloud run deploy holocall-api \
  --source ./backend \
  --region YOUR_REGION \
  --service-account YOUR_RUNTIME_SERVICE_ACCOUNT_EMAIL \
  --allow-unauthenticated
```

`--allow-unauthenticated` exposes the HTTP API publicly; authentication for application endpoints must still be enforced by HOLOCALL. If you prefer authenticated ingress, configure the client/API gateway accordingly. Do not include secrets on the command line.

Cloud Run injects `PORT`; the Nest server binds to `0.0.0.0`.

## 3. Set runtime configuration securely

In Cloud Run's service revision, set non-secret environment variables:

- `NODE_ENV=production`
- `API_PREFIX=api/v1`
- `FIREBASE_PROJECT_ID=YOUR_FIREBASE_PROJECT_ID`
- `FIREBASE_STORAGE_BUCKET=YOUR_EXACT_BUCKET_NAME`
- `FIREBASE_SIGNED_URL_EXPIRES=3600`
- `CORS_ORIGINS=YOUR_FIREBASE_HOSTING_ORIGIN`
- `REDIS_HOST`, `REDIS_PORT`, `REDIS_USERNAME`, `REDIS_PASSWORD`, and `REDIS_TLS` for the chosen Redis service (the application uses Redis queues; `localhost` is not a production Redis endpoint).
- `TURN_SERVER_URL`, `TURN_USERNAME`, and `TURN_PASSWORD` if TURN is configured.

Store `DATABASE_URL`, `JWT_SECRET`, and `JWT_REFRESH_SECRET` in Secret Manager and expose them to the Cloud Run service as secret environment variables. Generate independent high-entropy JWT secrets. Keep the Neon connection string private.

Do **not** set `FIREBASE_CLIENT_EMAIL`, `FIREBASE_PRIVATE_KEY`, or `GOOGLE_APPLICATION_CREDENTIALS` on Cloud Run. The attached service identity provides ADC. `GOOGLE_APPLICATION_CREDENTIALS` is only for local credentials or managed external credentials on other platforms; Cloud Run supplies its own runtime credentials.

## 4. Validate without modifying Neon

1. Confirm the Cloud Run revision reaches Ready and `/api/v1/health` returns healthy.
2. Confirm logs show no ADC, IAM, Storage, Redis, or Neon connection errors.
3. Test a small upload through the authenticated upload-url endpoint, then a signed read and delete using a disposable test object.
4. Test FCM using a real, consented test device token; do not invent tokens or use another person's device.
5. Test calls separately with two authorized devices and a configured TURN server.

Do not run `prisma db push`, `prisma migrate reset`, seeding, or any migration on the existing Neon database as part of deployment. The repository has no reviewed migration history; preserve the current database until its schema/data have been inspected and a safe, approved migration plan exists.

## Local development

Use `gcloud auth application-default login` for ADC. Signed URL generation additionally requires permission to call IAM `signBlob` as the service account; use a controlled impersonation setup rather than downloading a key. Never commit local ADC files.
