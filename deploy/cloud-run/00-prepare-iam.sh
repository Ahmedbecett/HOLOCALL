#!/usr/bin/env bash
# HOLOCALL — 00: IAM preparation for the Cloud Run runtime identity.
# SAFE TO RUN NOW: IAM changes do NOT require a billing account.
# Grants exactly two roles to holocall-runtime (no Owner/Editor/keys):
#   1. roles/firebasecloudmessaging.admin  (project)  -> FCM HTTP v1 send
#   2. roles/iam.serviceAccountTokenCreator (on itself) -> signJwt/signBlob via ADC (no JSON key)
set -euo pipefail

PROJECT_ID="${PROJECT_ID:-holocall-d288b}"
SA_NAME="${SA_NAME:-holocall-runtime}"
SA_EMAIL="${SA_EMAIL:-${SA_NAME}@${PROJECT_ID}.iam.gserviceaccount.com}"
SA_MEMBER="serviceAccount:${SA_EMAIL}"

echo "== Project: ${PROJECT_ID}"
echo "== Runtime SA: ${SA_EMAIL}"

echo "== 1/3 Grant roles/firebasecloudmessaging.admin (FCM v1 send)"
gcloud projects add-iam-policy-binding "${PROJECT_ID}" \
  --member="${SA_MEMBER}" \
  --role="roles/firebasecloudmessaging.admin"

echo "== 2/3 Grant roles/iam.serviceAccountTokenCreator ON the SA itself"
gcloud iam service-accounts add-iam-policy-binding "${SA_EMAIL}" \
  --member="${SA_MEMBER}" \
  --role="roles/iam.serviceAccountTokenCreator"

echo "== 3/3 Enable IAM Credentials API (needed for remote signing)"
# If this line fails with a "Billing required" error, keep it for after the
# billing account is linked (it is part of 10-deploy.sh as well).
gcloud services enable iamcredentials.googleapis.com --project="${PROJECT_ID}"

echo
echo "== Verify (expected: firebasecloudmessaging.admin at project level)"
gcloud projects get-iam-policy "${PROJECT_ID}" \
  --flatten="bindings" \
  --filter="bindings.members:${SA_MEMBER}" \
  --format="table(bindings.role)"

echo "== Verify (expected: iam.serviceAccountTokenCreator on the SA)"
gcloud iam service-accounts get-iam-policy "${SA_EMAIL}" \
  --format="table(bindings.role,bindings.members)"
