#!/usr/bin/env bash
# T04 Artifacts: collect CI evidence for one run into evidence/ and write a manifest linking it to its work order.
#   WO id comes from (first match): $WO_ID, PR title "[WO-nnnn]", branch name "wo/WO-nnnn-...", else "UNLINKED".
set -uo pipefail
OUT=${EVIDENCE_DIR:-evidence}
mkdir -p "$OUT"
SRC="${WO_ID:-} ${PR_TITLE:-} ${BRANCH:-$(git rev-parse --abbrev-ref HEAD 2>/dev/null)}"
WO=$(grep -oE 'WO-[0-9]{4}' <<<"$SRC" | head -1); WO=${WO:-UNLINKED}
SHA=${COMMIT_SHA:-$(git rev-parse HEAD)}
cp -r backend/target/surefire-reports "$OUT/" 2>/dev/null || true
for f in acceptance.log drill.log wave1.log wave2.log wave2-fees.log wave2-employees.log wave3-procurement.log wave3-library.log wave3-campus.log wave3-support.log wave3-transport.log wave4-placement.log wave4-research.log wave4-accreditation.log wave4-alumni.log pbas.log wave4-outreach.log tkt-0002.log backend.log frontend-lint.log; do [[ -f $f ]] && cp "$f" "$OUT/"; done
unit=$(cat "$OUT"/surefire-reports/*.txt 2>/dev/null | grep -oE 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+' | awk -F'[:,] *' '{r+=$2; f+=$4; e+=$6} END {printf "%d run, %d failed", r, f+e}')
drill=$(grep -oE 'Drill: [0-9]+ passed, [0-9]+ failed' "$OUT/drill.log" 2>/dev/null | sed 's/Drill: //')
acc=$(grep -oE 'Result: [0-9]+ passed, [0-9]+ failed' "$OUT/acceptance.log" 2>/dev/null | sed 's/Result: //')
cat > "$OUT/manifest.json" <<JSON
{
  "workOrder": "$WO",
  "commit": "$SHA",
  "branch": "${BRANCH:-}",
  "pullRequest": "${PR_NUMBER:-}",
  "runUrl": "${RUN_URL:-}",
  "createdAt": "$(date -u +%Y-%m-%dT%H:%M:%SZ)",
  "unitTests": "${unit:-not run}",
  "acceptanceTests": "${acc:-not run}",
  "recoveryDrill": "${drill:-not run}",
  "backendBuild": "${BACKEND_BUILD:-unknown}",
  "frontendBuild": "${FRONTEND_BUILD:-unknown}"
}
JSON
echo "evidence for $WO @ ${SHA:0:12}: unit ${unit:-not run}; acceptance ${acc:-not run}"
echo "name=evidence-$WO-${SHA:0:12}" >> "${GITHUB_OUTPUT:-/dev/null}"
