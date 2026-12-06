#!/usr/bin/env bash
# HOLOCALL — 10: Build & deploy the API to Cloud Run as holocall-runtime.
# PREREQUISITES (see CLOUD_RUN_DEPLOY_PLAN.md):
#   * A billing account linked to the project (API enablement requires it).
#   * ./00-prepare-iam.sh executed successfully.
#   * The deployer has: run.admin, iam.serviceAccountUser (on the SA),
#     artifactregistry.writer, cloudbuild.builds.builder, storage.objectAdmin.
#   * All secret values exported in YOUR shell below — nothing is stored in Git.
# No migrations are run; the container CMD is just `node dist/main`.
set -euo pipefail

PROJECT_ID="${PROJECT_ID:-holocall-d288b}"
SA_NAME="${SA_NAME:-holocall-runtime}"
REGION="${REGION:-europe-west1}"          # Tier 1 region -> free tier applies
SERVICE="${SERVICE:-holocall-api}"
REPO="${REPO:-holocall}"
SA_EMAIL="${SA_EMAIL:-${SA_NAME}@${PROJECT_ID}.iam.gserviceaccount.com}"

# ---- Required secret values (export in your shell; never commit them) ----
required=(DATABASE_URL JWT_SECRET JWT_REFRESH_SECRET REDIS_HOST REDIS_PASSWORD \
          S3_ENDPOINT S3_ACCESS_KEY S3_SECRET_KEY S3_BUCKET CORS_ORIGINS)
for v in "${required[@]}"; do
  if [ -z "${!v:-}" ]; then echo "ERROR: missing required env var: ${v}"; exit 1; fi
done

# ---- Non-secret defaults (mirrors render.yaml) ----
NODE_ENV="${NODE_ENV:-production}"
API_PREFIX="${API_PREFIX:-api/v1}"
REDIS_PORT="${REDIS_PORT:-6379}"
REDIS_USERNAME="${REDIS_USERNAME:-default}"
REDIS_TLS="${REDIS_TLS:-true}"
S3_REGION="${S3_REGION:-auto}"
S3_PRESIGNED_URL_EXPIRES="${S3_PRESIGNED_URL_EXPIRES:-3600}"
STUN_SERVER="${STUN_SERVER:-stun:stun.l.google.com:19302}"
TURN_SERVER_URL="${TURN_SERVER_URL:-}"
TURN_USERNAME="${TURN_USERNAME:-}"
TURN_PASSWORD="${TURN_PASSWORD:-}"
AVATAR_RECON_PROVIDER="${AVATAR_RECON_PROVIDER:-placeholder}"
JWT_EXPIRES_IN="${JWT_EXPIRES_IN:-15m}"
JWT_REFRESH_EXPIRES_IN="${JWT_REFRESH_EXPIRES_IN:-7d}"
# Cloud Run sets PORT=8080 automatically — do not override.
# FCM uses ADC with the attached runtime SA; only FCM_PROJECT_ID is needed (no JSON key — org policy blocks it).
FCM_PROJECT_ID="${FCM_PROJECT_ID:-holocall-d288b}"

VERSION="${VERSION:-$(git rev-parse --short HEAD 2>/dev/null || echo manual)}"
IMAGE="${REGION}-docker.pkg.dev/${PROJECT_ID}/${REPO}/${SERVICE}:${VERSION}"

cd "$(dirname "$0")/../.."   # repo root
gcloud config set project "${PROJECT_ID}"

echo "== 1/4 Enable APIs (requires billing link)"
gcloud services enable run.googleapis.com artifactregistry.googleapis.com \
  iamcredentials.googleapis.com cloudbuild.googleapis.com

echo "== 2/4 Ensure Artifact Registry repo '${REPO}' in ${REGION}"
gcloud artifacts repositories describe "${REPO}" --location "${REGION}" >/dev/null 2>&1 || \
gcloud artifacts repositories create "${REPO}" \
  --repository-format=docker --location="${REGION}" --description="HOLOCALL backend images"

echo "== 3/4 Build & push: ${IMAGE}"
gcloud builds submit ./backend --tag "${IMAGE}"

echo "== 4/4 Deploy ${SERVICE} with runtime SA ${SA_EMAIL}"
ENV_FILE="$(mktemp)"
trap 'rm -f "${ENV_FILE}"' EXIT
cat > "${ENV_FILE}" <<EOF
NODE_ENV: "${NODE_ENV}"
API_PREFIX: "${API_PREFIX}"
DATABASE_URL: "${DATABASE_URL}"
JWT_SECRET: "${JWT_SECRET}"
JWT_REFRESH_SECRET: "${JWT_REFRESH_SECRET}"
JWT_EXPIRES_IN: "${JWT_EXPIRES_IN}"
JWT_REFRESH_EXPIRES_IN: "${JWT_REFRESH_EXPIRES_IN}"
REDIS_HOST: "${REDIS_HOST}"
REDIS_PORT: "${REDIS_PORT}"
REDIS_USERNAME: "${REDIS_USERNAME}"
REDIS_PASSWORD: "${REDIS_PASSWORD}"
REDIS_TLS: "${REDIS_TLS}"
S3_ENDPOINT: "${S3_ENDPOINT}"
S3_REGION: "${S3_REGION}"
S3_ACCESS_KEY: "${S3_ACCESS_KEY}"
S3_SECRET_KEY: "${S3_SECRET_KEY}"
S3_BUCKET: "${S3_BUCKET}"
S3_PRESIGNED_URL_EXPIRES: "${S3_PRESIGNED_URL_EXPIRES}"
CORS_ORIGINS: "${CORS_ORIGINS}"
FCM_PROJECT_ID: "${FCM_PROJECT_ID}"
STUN_SERVER: "${STUN_SERVER}"
TURN_SERVER_URL: "${TURN_SERVER_URL}"
TURN_USERNAME: "${TURN_USERNAME}"
TURN_PASSWORD: "${TURN_PASSWORD}"
AVATAR_RECON_PROVIDER: "${AVATAR_RECON_PROVIDER}"
EOF

gcloud run deploy "${SERVICE}" \
  --image "${IMAGE}" \
  --region "${REGION}" \
  --service-account "${SA_EMAIL}" \
  --allow-unauthenticated \
  --min-instances 0 \
  --max-instances 2 \
  --timeout 3600 \
  --cpu 1 \
  --memory 1Gi \
  --env-vars-file "${ENV_FILE}"

URL="$(gcloud run services describe "${SERVICE}" --region "${REGION}" \
  --format='value(status.url)')"
SA_USED="$(gcloud run services describe "${SERVICE}" --region "${REGION}" \
  --format='value(template.serviceAccountName)')"

echo
echo "Service URL: ${URL}"
echo "Runtime SA:  ${SA_USED}"
echo "Next step:   ./deploy/cloud-run/20-smoke-test.sh ${URL}"
