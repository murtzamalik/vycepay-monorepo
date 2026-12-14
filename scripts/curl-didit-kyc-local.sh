#!/usr/bin/env bash
# Local curls for Didit KYC (BFF or kyc-service).
# Callers: engineers / CI smoke. APIs: POST+GET /api/v1/kyc/didit/session
# Usage:
#   BASE=http://127.0.0.1:8083 CUSTOMER_ID=<externalId> ./scripts/curl-didit-kyc-local.sh
#   BASE=http://127.0.0.1:9080 TOKEN=<jwt> ./scripts/curl-didit-kyc-local.sh
set -euo pipefail

BASE="${BASE:-http://127.0.0.1:8083}"
VENDOR_DATA="${VENDOR_DATA:-712345678}"
AUTH_ARGS=()
if [[ -n "${TOKEN:-}" ]]; then
  AUTH_ARGS=(-H "Authorization: Bearer ${TOKEN}")
elif [[ -n "${CUSTOMER_ID:-}" ]]; then
  AUTH_ARGS=(-H "X-Customer-Id: ${CUSTOMER_ID}")
else
  echo "Set TOKEN=<jwt> or CUSTOMER_ID=<externalId>" >&2
  exit 1
fi

echo "=== POST $BASE/api/v1/kyc/didit/session ==="
CREATE=$(curl -sS -X POST "$BASE/api/v1/kyc/didit/session" \
  "${AUTH_ARGS[@]}" \
  -H "Content-Type: application/json" \
  -d "{\"vendorData\":\"$VENDOR_DATA\"}")
echo "$CREATE" | python3 -m json.tool
SESSION_ID=$(echo "$CREATE" | python3 -c "import sys,json; d=json.load(sys.stdin); x=d.get('data') or d; print(x.get('sessionId') or x.get('session_id') or '')")
test -n "$SESSION_ID"

echo "=== GET $BASE/api/v1/kyc/didit/session/$SESSION_ID ==="
curl -sS "$BASE/api/v1/kyc/didit/session/$SESSION_ID" \
  "${AUTH_ARGS[@]}" | python3 -m json.tool

echo "SESSION_ID=$SESSION_ID"
