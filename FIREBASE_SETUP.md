# Firebase deployment notes

## Firebase Hosting (web frontend)

The web demo is configured for static export. From the repository root:

```sh
npm --prefix web-demo ci
npm --prefix web-demo run build
npx firebase-tools deploy --only hosting --project YOUR_FIREBASE_PROJECT_ID
```

The exported site is written to `web-demo/out`, which is the `firebase.json` Hosting public directory. Choose Firebase Hosting or Vercel as the canonical frontend URL; deploying both is optional and does not improve API availability.

## Firebase Storage and Cloud Messaging (Render backend)

The backend uses Firebase Admin SDK with the same service-account identity for Storage and FCM. Create the Firebase project, enable Cloud Storage, create the bucket, and attach billing (Blaze is required for Firebase Storage). Add these environment variables in Render, never in Git:

- `FIREBASE_PROJECT_ID`: project ID
- `FIREBASE_CLIENT_EMAIL`: service-account email
- `FIREBASE_PRIVATE_KEY`: private key from the service-account JSON; preserve newlines or encode them as `\\n`
- `FIREBASE_STORAGE_BUCKET`: exact bucket name shown in Firebase/Google Cloud
- `FIREBASE_SIGNED_URL_EXPIRES`: signed URL lifetime in seconds (default 3600)

Grant the service account only the Storage object permissions and FCM permissions the app needs. Configure the bucket's CORS policy to allow the final Firebase Hosting/custom domain origin for browser uploads. The backend issues short-lived signed POST upload policies that constrain object key, content type, and maximum size; it issues short-lived signed read URLs and deletes objects through the Admin SDK.

The authenticated endpoint `POST /api/v1/notifications/devices/register` stores a device's FCM token. Push delivery is sent only to registered device tokens. The Android client still needs to obtain its FCM token and call this endpoint after login/token refresh.

## Limits and remaining integrations

- Firebase Storage requires the Blaze billing plan. No-cost quotas may apply, but overage can be billed; configure budget alerts.
- Firebase Hosting serves the static frontend; it does not replace Render API hosting.
- FCM can deliver push notifications, but it does not provide call media or 3D avatar reconstruction. Calls still need working WebRTC clients, signaling authorization, and TURN for reliable NAT traversal.
- The avatar reconstruction adapter is still a placeholder. Storage now stores files; it does not create a 3D human model.
- The current repository still has email/password auth; Google-only OAuth and Brevo email delivery require separate implementation and valid OAuth/SMTP configuration before those features can be claimed complete.
