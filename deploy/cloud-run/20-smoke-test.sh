#!/usr/bin/env bash
# HOLOCALL — 20: Post-deploy smoke test against the Cloud Run service.
# Usage: ./20-smoke-test.sh https://holocall-api-xxxxxxxx-ew.a.run.app
# Keep Render running and untouched until this script passes fully.
set -uo pipefail

BASE="${1:?Usage: $0 https://<service-url>}"
BASE="${BASE%/}"
API="${BASE}/api/v1"
FAIL=0

step() { echo; echo "== $* =="; }

step "1) Health + database"
HEALTH="$(curl -fsS "${API}/health" 2>/dev/null || true)"
echo "${HEALTH}"
echo "${HEALTH}" | grep -q 'healthy' || { echo "FAILED: health is not healthy"; FAIL=1; }

step "2) OpenAPI docs"
CODE="$(curl -s -o /dev/null -w '%{http_code}' "${BASE}/api/docs")"
echo "HTTP ${CODE}"; [ "${CODE}" = "200" ] || FAIL=1

step "3) Protected route without token (expect 401)"
CODE="$(curl -s -o /dev/null -w '%{http_code}' "${API}/users/me")"
echo "HTTP ${CODE}"; [ "${CODE}" = "401" ] || { echo "FAILED: expected 401"; FAIL=1; }

step "4) CORS preflight"
curl -s -o /dev/null -D - -X OPTIONS "${API}/health" \
  -H "Origin: https://example.com" \
  -H "Access-Control-Request-Method: GET" | grep -i "access-control" || \
  { echo "FAILED: no CORS headers"; FAIL=1; }

step "5) Socket.IO handshake (WebSockets enabled)"
HANDSHAKE="$(curl -fsS "${BASE}/socket.io/?EIO=4&transport=polling" 2>/dev/null || true)"
echo "${HANDSHAKE}"
echo "${HANDSHAKE}" | grep -q '"sid"' || { echo "FAILED: no Socket.IO session"; FAIL=1; }

step "6) Runtime identity check (manual)"
echo "gcloud run services describe holocall-api --region europe-west1 \\"
echo "  --format='value(template.serviceAccountName)'"
echo "Expected: holocall-runtime@<project>.iam.gserviceaccount.com"

echo
if [ "${FAIL}" = "0" ]; then
  echo "SMOKE TEST PASSED"
else
  echo "SMOKE TEST FAILED — keep Render as-is and investigate Cloud Run logs:"
  echo "  gcloud run services logs read holocall-api --region europe-west1"
  exit 1
fi
