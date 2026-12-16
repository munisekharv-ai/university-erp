#!/usr/bin/env bash
# W07 Support: file-based support tickets linked to work orders.
#   scripts/ticket.sh new <institution> <severity> "<summary>" "<details>"
#   scripts/ticket.sh link TKT-0001 WO-0003
#   scripts/ticket.sh status TKT-0001 <OPEN|IN_PROGRESS|FIX_IN_STAGING|VERIFIED|CLOSED> "<note>"
#   scripts/ticket.sh show TKT-0001
set -euo pipefail
ROOT=$(git rev-parse --show-toplevel); DIR=$ROOT/ops/support; mkdir -p "$DIR"
now() { date -u +%Y-%m-%dT%H:%M:%SZ; }
f() { echo "$DIR/$1.json"; }
case ${1:-} in
  new)
    inst=${2:?institution} sev=${3:?severity} sum=${4:?summary} det=${5:-}
    last=$(ls "$DIR" 2>/dev/null | grep -oE 'TKT-[0-9]{4}' | sort | tail -1 | grep -oE '[0-9]+' || echo 0)
    id=$(printf 'TKT-%04d' $((10#$last + 1)))
    jq -n --arg id "$id" --arg i "$inst" --arg s "$sev" --arg sum "$sum" --arg d "$det" --arg at "$(now)" \
      '{id:$id, institution:$i, severity:$s, summary:$sum, details:$d, status:"OPEN", workOrders:[], raisedAt:$at,
        history:[{at:$at, status:"OPEN", note:"raised"}]}' > "$(f $id)"
    echo "$id" ;;
  link)
    t=$(mktemp); jq --arg w "${3:?WO}" '.workOrders += [$w] | .workOrders |= unique' "$(f ${2:?id})" > "$t" && mv "$t" "$(f $2)"; echo "$2 -> $3" ;;
  status)
    [[ ${3:-} =~ ^(OPEN|IN_PROGRESS|FIX_IN_STAGING|VERIFIED|CLOSED)$ ]] || { echo "bad status"; exit 1; }
    t=$(mktemp); jq --arg s "$3" --arg n "${4:-}" --arg at "$(now)" '.status=$s | .history += [{at:$at,status:$s,note:$n}]' "$(f ${2:?id})" > "$t" && mv "$t" "$(f $2)"; echo "$2 -> $3" ;;
  show) jq . "$(f ${2:?id})" ;;
  *) sed -n '2,7p' "$0"; exit 1 ;;
esac
