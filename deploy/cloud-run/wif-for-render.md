# Workload Identity Federation for Render → GCP (keyless, no JSON key)

**Status:** optional. Without this, Render intentionally skips FCM push and
relies on the polling fallback (`hooks/useIncomingCallWatcher.ts`). Calls and
messages work; only background push is skipped. Configure WIF only if you want
Render itself to send FCM pushes.

**Problem:** Org policy blocks creation of service-account private keys, so
`FIREBASE_SERVICE_ACCOUNT_JSON` cannot be generated. Render has no GCP
metadata server, so ADC alone does not work there. WIF lets Render
authenticate to GCP without any long-lived secret.

## Option A — Render OIDC as WIF identity provider (preferred if Render exposes OIDC)

If your Render service can present an OIDC token (check Render docs for
`render.com` issuer support):

1. Create a WIF pool + provider for the Render OIDC issuer:

```bash
PROJECT_ID=holocall-d288b
POOL=render-pool
PROVIDER=render-oidc

gcloud iam workload-identity-pools create "$POOL" \
  --project="$PROJECT_ID" --location=global --display-name="Render"

gcloud iam workload-identity-pools providers create-oidc "$PROVIDER" \
  --project="$PROJECT_ID" --location=global \
  --workload-identity-pool="$POOL" \
  --issuer-uri="https://oidc.render.com" \
  --attribute-mapping="google.subject=assertion.sub,attribute.service=assertion.aud" \
  --attribute-condition="assertion.aud=='holocall-api'"
```

2. Allow the Render-attested identity to impersonate the runtime SA:

```bash
SA=holocall-runtime@holocall-d288b.iam.gserviceaccount.com
# principalSet for the pool, or principalSubject for a single service
gcloud iam service-accounts add-iam-policy-binding "$SA" \
  --member="principalSet://iam.googleapis.com/projects/PROJECT_NUMBER/locations/global/workloadIdentityPools/$POOL/*" \
  --role=roles/iam.workloadIdentityUser

# Also grant token-creator on itself for firebase-admin remote signing
gcloud iam service-accounts add-iam-policy-binding "$SA" \
  --member="principalSet://iam.googleapis.com/projects/PROJECT_NUMBER/locations/global/workloadIdentityPools/$POOL/*" \
  --role=roles/iam.serviceAccountTokenCreator
```

3. Generate the external-account JSON file (no private key inside — only STS endpoints):

```bash
gcloud iam workload-identity-pools create-cred-config \
  projects/PROJECT_NUMBER/locations/global/workloadIdentityPools/$POOL/providers/$PROVIDER \
  --service-account="$SA" \
  --output-file=render-wif-credentials.json \
  --credential-source-file=/var/run/render-oidc-token \
  --credential-source-type=text
```

Mount `render-wif-credentials.json` on Render (Secret File) and set:

```
GOOGLE_APPLICATION_CREDENTIALS=/etc/secrets/render-wif-credentials.json
FCM_PROJECT_ID=holocall-d288b
```

`firebase-admin` will exchange the Render OIDC token for a GCP access token via
STS/IAM Credentials and send FCM — no JSON key.

## Option B — External-account file with URL-sourced credential (generic)

If Render cannot emit OIDC, use any credential Render can supply via HTTPS
(e.g. a short-lived Render API token) as `credential_source.url`:

```bash
gcloud iam workload-identity-pools create-cred-config \
  projects/PROJECT_NUMBER/locations/global/workloadIdentityPools/$POOL/providers/$PROVIDER \
  --service-account="$SA" \
  --output-file=render-wif-credentials.json \
  --credential-source-file="" \
  --credential-source-type=url \
  --credential-source-url="https://api.render.com/..." \
  --credential-source-headers="Authorization=Bearer $RENDER_TOKEN"
```

## Option C — Token-broker: keep FCM on Cloud Run only (simplest)

Keep Render stateless for push. Instead of WIF, add an internal Cloud Run
endpoint `POST /api/v1/internal/fcm/send` authenticated by a shared
`INTERNAL_FCM_TOKEN` (Secret Manager / Render env `sync:false`). Render
forwards `{ tokens, message }` to Cloud Run, which sends via ADC. No
credential leaves GCP; Render never holds GCP IAM.

```ts
// Cloud Run: guard with INTERNAL_FCM_TOKEN, then fcmService.sendToTokens(...)
// Render: POST to https://holocall-api-xxx.a.run.app/api/v1/internal/fcm/send
// with Authorization: Bearer <INTERNAL_FCM_TOKEN>
```

This option needs no WIF pool and is recommended if you already plan to
run the API on Cloud Run.

## Verify

```bash
# On Cloud Run (ADC) — already works:
curl -s https://holocall-api-xxx.a.run.app/api/v1/health/fcm | jq .

# Expected on Cloud Run with correct IAM:
# { enabled: true, projectId: "holocall-d288b",
#   permissionCheck: "passed (invalid-argument as expected — credentials valid)" }

# On Render without WIF — expected:
# { enabled: false, hint: "FCM not initialized (expected on Render without WIF..." }

# End-to-end: register a device + trigger a call
curl -X PUT https://holocall-api-xxx.a.run.app/api/v1/devices \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"pushToken":"...","platform":"android"}'
curl -X POST https://holocall-api-xxx.a.run.app/api/v1/calls \
  -H "Authorization: Bearer $TOKEN" -d '{"calleeId":"..."}'
# Then tail Cloud Run logs:
gcloud run services logs read holocall-api --region europe-west1 --limit 50
```

## Required IAM (same for all keyless paths)

- `roles/firebasecloudmessaging.admin` on project `holocall-d288b` → `fcm.send`
- `roles/iam.serviceAccountTokenCreator` on `holocall-runtime@holocall-d288b.iam.gserviceaccount.com` itself → `iam.serviceAccounts.signJwt/signBlob`
- `iamcredentials.googleapis.com` enabled

Run `deploy/cloud-run/00-prepare-iam.sh` (safe before billing).

## Security notes

- Never commit `*.json` credentials to Git.
- Do not log tokens or credentials; health endpoints expose only booleans/mode.
- External-account files contain no private key — they hold STS URLs + project
  number; the actual secret is the short-lived OIDC/URL credential Render supplies.
