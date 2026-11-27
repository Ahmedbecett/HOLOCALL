# Firebase setup for HOLOCALL

For the strict no-billing mode selected by the user, follow [`ZERO_COST_MVP.md`](ZERO_COST_MVP.md) and leave Firebase Admin disabled. The Storage/FCM instructions below describe a later, billing-enabled phase only.

## Firebase Hosting (web frontend)

The web demo is configured for static export. From the repository root:

```sh
npm --prefix web-demo ci
npm --prefix web-demo run build
npx firebase-tools deploy --only hosting --project YOUR_FIREBASE_PROJECT_ID
```

The exported site is written to `web-demo/out`, which is the `firebase.json` Hosting public directory. Choose Firebase Hosting or Vercel as the canonical frontend URL; deploying both is optional and does not improve API availability.

## Firebase Storage and Cloud Messaging (keyless backend auth)

The backend uses Firebase Admin SDK with Application Default Credentials (ADC). It does not read or require a downloaded service-account private key. Production should run on Cloud Run with a dedicated service identity attached to the service. Do not create or commit service-account key files.

1. Use the Firebase project and bucket intended for HOLOCALL. Enable Cloud Storage and Cloud Messaging; Firebase Storage requires Blaze billing.
2. Create a dedicated runtime service account in Google Cloud IAM, but do not create a key for it.
3. Attach that service account as the Cloud Run service identity.
4. Grant it `Storage Object Admin` (`roles/storage.objectAdmin`) on the HOLOCALL bucket only, and `Firebase Cloud Messaging API Admin` (`roles/firebasecloudmessaging.admin`) on the project (or use a reviewed custom role with the required permissions).
5. Signed POST upload policies and signed read URLs require IAM `signBlob` signing. Enable the IAM Service Account Credentials API. Grant the runtime identity permission to sign as itself (`roles/iam.serviceAccountTokenCreator` on that same service account); a custom role containing only `iam.serviceAccounts.signBlob` is narrower when permitted by organization policy.
6. Set these non-key configuration values on Cloud Run:
   - `FIREBASE_PROJECT_ID`: Firebase/Google Cloud project ID
   - `FIREBASE_STORAGE_BUCKET`: exact bucket name shown in Firebase/Google Cloud
   - `FIREBASE_SIGNED_URL_EXPIRES`: signed URL lifetime in seconds (default 3600)

Cloud Run supplies ADC using the attached service identity. Do not set `GOOGLE_APPLICATION_CREDENTIALS` in Cloud Run. For local development, use `gcloud auth application-default login`; for signed-URL tests, the developer identity must be authorized to impersonate/sign as the dedicated service account. Never store local credentials in Git.

Configure the bucket's CORS policy to allow the final Firebase Hosting/custom domain origin for browser uploads. The backend issues short-lived signed POST upload policies that constrain object key, content type, and maximum size; it issues short-lived signed read URLs and deletes objects through the Admin SDK.

The authenticated endpoint `POST /api/v1/notifications/devices/register` stores a device's FCM token. Push delivery is sent only to registered device tokens. The Android client still needs to obtain its FCM token and call this endpoint after login/token refresh.

## Cloud Run deployment

See [`CLOUD_RUN_DEPLOY.md`](CLOUD_RUN_DEPLOY.md) for deployment, Neon/Redis configuration, service identity permissions, and validation steps. Keep Neon unchanged; do not run schema migrations or `db push` as part of deployment.

Render can also use ADC through its managed OIDC/WIF integration, but Render documents that managed OIDC requires a Pro workspace or higher. If using Render Pro, configure `GCP_WORKLOAD_IDENTITY_PROVIDER`; Render creates the external-account credential file and sets `GOOGLE_APPLICATION_CREDENTIALS` itself. Do not set that variable manually. On Render Hobby/free, use Cloud Run or another supported keyless identity provider rather than supplying a long-lived key.

## Limits and remaining integrations

- Firebase Storage requires the Blaze billing plan. No-cost quotas may apply, but overage can be billed; configure budget alerts.
- Firebase Hosting serves the static frontend; it does not replace API hosting.
- FCM can deliver push notifications, but it does not provide call media or 3D avatar reconstruction. Calls still need working WebRTC clients, signaling authorization, and TURN for reliable NAT traversal.
- The avatar reconstruction adapter is still a placeholder. Storage now stores files; it does not create a 3D human model.
- The current repository still has email/password auth; Google-only OAuth and Brevo email delivery require separate implementation and valid OAuth/SMTP configuration before those features can be claimed complete.
