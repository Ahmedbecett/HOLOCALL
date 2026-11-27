# HOLOCALL strict zero-billing MVP

This profile is for development and a small validation beta with **no Cloud billing account and no paid service commitments**. A free quota is not a promise that a provider will never require payment details or charge above limits; check each dashboard before enabling a usage-metered product.

## What can run in this profile

- Static frontend on Firebase Hosting's no-billing plan, within its published limits.
- Nest backend on Render Free. Expect cold starts: free web services spin down after 15 minutes of inactivity and can take about a minute to wake; Render documents 750 free instance hours per workspace/month. If no payment method is attached, over-limit service is suspended rather than billed, but availability is affected. See https://render.com/docs/free.
- Existing Neon free database, only within the account's actual free-plan limits. Keep the current database; do not migrate or reset it.
- Cloudflare free DNS/WAF settings, if needed. Do not enable metered R2, Workers paid features, or other paid products without reviewing their billing gates.

## Explicitly disabled in zero-billing mode

Set `ENABLE_FIREBASE_ADMIN=false` (the default in `render.yaml`). This avoids requiring ADC on Render Free and lets the API start without a service-account key. When disabled:

- Storage upload, read-link, and delete operations return service unavailable. No user media or avatar models are stored; the backend does not create fake media.
- In-app notification records may still be stored in Neon, but server-side FCM push delivery is skipped.
- Do not enable Firebase Storage: Firebase Storage requires the Blaze billing plan, so it is not part of a strict no-billing profile.
- Cloud Run is not used; its API enablement/deployment requires a billing account in the user's current project.

If `ENABLE_FIREBASE_ADMIN` is later turned on, the runtime must provide ADC (for example an attached Cloud Run service identity or Render Pro OIDC/WIF), and Firebase project/bucket settings plus least-privilege IAM roles must be configured. Never use or commit a service-account private key.

## Product scope for the first validation

Start with the smallest useful consent-based flow: onboarding, profiles, finding/inviting contacts, and text messaging. The current code still implements email/password auth; Google-only sign-in has not been implemented yet and must be finished before this can be called the user's intended MVP. Avatar reconstruction is still a placeholder. Reliable calls across different networks need TURN; omit that promise until a no-cost TURN option is tested. Do not request or store people's photos or generated avatars while storage is disabled.

Keep the beta small and invite-only, measure whether users return, and seek revenue/financing before activating paid storage, always-on compute, a TURN relay, or 3D reconstruction. Do not promise uninterrupted service on free tiers.
