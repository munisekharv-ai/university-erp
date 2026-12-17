#!/usr/bin/env bash
# W08 Reporting: weekly delivery metrics from GitHub Actions, PRs, work orders
# and the human decisions log.
#   scripts/weekly-report.sh <from YYYY-MM-DD> <to YYYY-MM-DD> [repo]
# Prints Markdown. Needs gh (REST only) and jq.
set -euo pipefail
FROM=${1:?from date}; TO=${2:?to date}; REPO=${3:-munisekharv-ai/university-erp}
ROOT=$(cd "$(dirname "$0")/.." && pwd)
END="${TO}T23:59:59Z"; START="${FROM}T00:00:00Z"
inrange='select(.t >= $s and .t <= $e)'

runs=$(gh api "repos/$REPO/actions/runs?per_page=100&created=${FROM}..${TO}" \
  --jq '[.workflow_runs[] | {id, event, branch: .head_branch, conclusion, attempt: .run_attempt,
         t: .created_at,
         mins: (((.updated_at|fromdate) - (.created_at|fromdate))/60)}]')
prs=$(gh api "repos/$REPO/pulls?state=closed&base=main&per_page=100" \
  --jq "[.[] | select(.merged_at != null) | {n: .number, t: .merged_at, title}]")
prs=$(jq --arg s "$START" --arg e "$END" "[.[] | $inrange]" <<<"$prs")

total=$(jq length <<<"$runs")
done_runs=$(jq '[.[]|select(.conclusion=="success" or .conclusion=="failure")]|length' <<<"$runs")
failed=$(jq '[.[]|select(.conclusion=="failure")]|length' <<<"$runs")
cancelled=$(jq '[.[]|select(.conclusion=="cancelled")]|length' <<<"$runs")
reruns=$(jq '[.[]|select(.attempt>1)]|length' <<<"$runs")
mins=$(jq '[.[].mins]|add // 0|.*10|round/10' <<<"$runs")
merged=$(jq length <<<"$prs")

# Work orders: verified in range, and whether any person routed them by hand
wo=$(for f in "$ROOT"/ops/work-orders/WO-*.json; do jq -c '{id, status, agent, history}' "$f"; done | jq -s '.')
wo_verified=$(jq --arg s "$START" --arg e "$END" '[.[] | select(any(.history[]; .status=="VERIFIED" and .at >= $s and .at <= $e))] | length' <<<"$wo")
wo_manual=$(jq --arg s "$START" --arg e "$END" '[.[] | select(any(.history[]; .status=="VERIFIED" and .at >= $s and .at <= $e)) | select(any(.history[]; (.note // "") | test("rerouted|manual"; "i")))] | length' <<<"$wo")

# Recoveries: a failed run on a branch followed by a later green run on the same branch
recovered=$(jq '[group_by(.branch)[] | sort_by(.t) | select((map(.conclusion)|index("failure")) as $i | $i != null and (.[$i+1:]|any(.conclusion=="success")))] | length' <<<"$runs")

decisions=$(awk -F'|' -v s="$FROM" -v e="$TO" 'NR>2 && $2 ~ /20[0-9][0-9]-/ {d=$2; gsub(/ /,"",d); if (d>=s && d<=e) n++} END{print n+0}' "$ROOT/ops/decisions.md")

cost="n/a"; [ "$merged" -gt 0 ] && cost=$(jq -n "$mins/$merged*10|round/10")

cat <<MD
# Weekly delivery report: $FROM to $TO

| Metric | Value |
|---|---:|
| Work orders verified | $wo_verified |
| Work orders completed without manual routing | $((wo_verified - wo_manual)) |
| CI runs (finished / failed / cancelled) | $total ($done_runs / $failed / $cancelled) |
| Failed CI runs fixed and green on the same branch | $recovered |
| Re-run attempts | $reruns |
| Human decisions | $decisions |
| Changes merged to main | $merged |
| CI compute, runner minutes | $mins |
| Compute per verified change, runner minutes | $cost |

## CI runs
| Run | Event | Branch | Result | Minutes |
|---|---|---|---|---:|
$(jq -r '.[] | "| \(.id) | \(.event) | \(.branch) | \(.conclusion) | \(.mins*10|round/10) |"' <<<"$runs")

## Merged to main
$(jq -r 'if length==0 then "None." else .[] | "- PR \(.n): \(.title)" end' <<<"$prs")

## Decisions
$(awk -F'|' -v s="$FROM" -v e="$TO" 'NR>2 && $2 ~ /20[0-9][0-9]-/ {d=$2; gsub(/ /,"",d); if (d>=s && d<=e) print "-"$2":"$4}' "$ROOT/ops/decisions.md")
MD
