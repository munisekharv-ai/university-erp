#!/usr/bin/env bash
# W04 Staging Verification (T05): health, acceptance tests, observability, and a verification record.
#   API=http://localhost:8081/api bash scripts/staging-verify.sh
set -uo pipefail
API=${API:-http://localhost:8081/api}
BASE=${API%/api}
OUT=${EVIDENCE_DIR:-evidence}; mkdir -p "$OUT"
FAIL=0
step() { echo "== $*"; }

step "Health"
health=$(curl -s "$BASE/actuator/health")
echo "$health" | jq -c '{status, results: .components.results}'
[[ $(jq -r .status <<<"$health") == UP ]] || { echo "backend is not UP"; FAIL=1; }

step "Acceptance tests against staging"
API=$API bash "$(dirname "$0")/pilot-acceptance.sh" | tee "$OUT/staging-acceptance.log"
[[ ${PIPESTATUS[0]} -eq 0 ]] || FAIL=1

step "Observability"
TOKEN=$(curl -s -X POST "$API/auth/login" -H 'Content-Type: application/json' -d "{\"username\":\"admin\",\"password\":\"${ADMIN_PASSWORD:-Admin@123}\"}" | jq -r .accessToken)
metric() { curl -s "$BASE/actuator/metrics/$1${2:+?tag=$2}" -H "Authorization: Bearer $TOKEN" | jq -r '.measurements[0].value // "n/a"'; }
created=$(metric erp.results.created); failures=$(metric erp.results.failures)
echo "results created: $created, result failures (injected and recovered): $failures"
[[ $created != n/a ]] || { echo "metrics endpoint not available"; FAIL=1; }
health=$(curl -s "$BASE/actuator/health")

jq -n --arg api "$API" --arg at "$(date -u +%Y-%m-%dT%H:%M:%SZ)" --arg commit "$(git rev-parse HEAD 2>/dev/null)" \
      --arg acc "$(grep -oE '[0-9]+ passed, [0-9]+ failed' "$OUT/staging-acceptance.log" | tail -1)" \
      --arg created "$created" --arg failures "$failures" --argjson health "$health" --arg ok "$([[ $FAIL -eq 0 ]] && echo true || echo false)" \
  '{workflow:"W04 Staging Verification", environment:$api, commit:$commit, verifiedAt:$at, passed:($ok=="true"),
    acceptance:$acc, metrics:{resultsCreated:$created, resultFailures:$failures}, health:{status:$health.status, results:$health.components.results}}' \
  > "$OUT/staging-verification.json"
cat "$OUT/staging-verification.json"
exit $FAIL
