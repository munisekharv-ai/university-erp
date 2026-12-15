#!/usr/bin/env bash
# T02 Work Orders: a file-based work-order registry tied to Git branches and isolated worktrees.
#
#   scripts/wo.sh new <agent> "<title>" [acceptance check ...]   create WO, branch, worktree; pin base commit
#   scripts/wo.sh list                                          list work orders known to this clone
#   scripts/wo.sh show WO-0001                                  print one work order
#   scripts/wo.sh status WO-0001 <STATUS> [note]                OPEN | IN_PROGRESS | IN_REVIEW | VERIFIED | DONE | BLOCKED | CANCELLED
#   scripts/wo.sh close WO-0001                                 mark DONE and remove its worktree
#   scripts/wo.sh resume WO-0001                                after a coordinator restart: rebuild the worktree from origin
#
# Each work order lives in ops/work-orders/WO-nnnn.json on its own branch wo/WO-nnnn-<slug>,
# so parallel agents never edit the same file. Worktrees go to $WO_WORKTREES (default ../erp-worktrees).
# Base commit: $WO_BASE (default origin/main if it exists, else HEAD).
set -euo pipefail
ROOT=$(git rev-parse --show-toplevel)
DIR=ops/work-orders
WT_ROOT=${WO_WORKTREES:-$(dirname "$ROOT")/erp-worktrees}
AGENTS="C01 C02 C03 C04 C05 C06 $(printf 'M%02d ' $(seq 1 21))"
now() { date -u +%Y-%m-%dT%H:%M:%SZ; }
die() { echo "wo: $*" >&2; exit 1; }
need_jq() { command -v jq >/dev/null || die "jq is required"; }

# All work-order ids visible locally: files in this checkout, in worktrees, and on wo/* branches (local and remote).
known_ids() {
  { ls "$ROOT/$DIR" 2>/dev/null; ls "$WT_ROOT" 2>/dev/null; git -C "$ROOT" for-each-ref --format='%(refname:short)' refs/heads/wo refs/remotes/origin/wo 2>/dev/null; } \
    | grep -oE 'WO-[0-9]{4}' | sort -u
}

find_file() { # WO id -> path of its JSON (worktree first, then this checkout)
  local id=$1
  for f in "$WT_ROOT/$id/$DIR/$id.json" "$ROOT/$DIR/$id.json"; do [[ -f $f ]] && { echo "$f"; return; }; done
  die "$id not found in $WT_ROOT/$id or $ROOT/$DIR"
}

cmd_new() {
  need_jq
  local agent=${1:-} title=${2:-}; shift 2 || true
  [[ -n $agent && -n $title ]] || die 'usage: wo.sh new <agent> "<title>" [acceptance check ...]'
  [[ " $AGENTS " == *" $agent "* ]] || die "unknown agent $agent (use one of: $AGENTS)"
  local last; last=$(known_ids | tail -1 | grep -oE '[0-9]+' || echo 0)
  local id; id=$(printf 'WO-%04d' $((10#$last + 1)))
  local slug; slug=$(tr 'A-Z' 'a-z' <<<"$title" | tr -cs 'a-z0-9' '-' | sed 's/^-//; s/-$//' | cut -c1-40)
  local base_ref=${WO_BASE:-}
  if [[ -z $base_ref ]]; then git -C "$ROOT" rev-parse -q --verify origin/main >/dev/null && base_ref=origin/main || base_ref=HEAD; fi
  local base; base=$(git -C "$ROOT" rev-parse "$base_ref")
  local branch="wo/$id-$slug" wt="$WT_ROOT/$id"
  mkdir -p "$WT_ROOT"
  git -C "$ROOT" worktree add -q -b "$branch" "$wt" "$base"
  mkdir -p "$wt/$DIR"
  local checks; checks=$(printf '%s\n' "$@" | jq -R . | jq -s 'map(select(length>0))')
  jq -n --arg id "$id" --arg title "$title" --arg agent "$agent" --arg branch "$branch" --arg base "$base" \
        --arg baseRef "$base_ref" --arg at "$(now)" --arg by "${WO_REQUESTER:-$(git config user.name || echo unknown)}" --argjson checks "$checks" '
    { id: $id, title: $title, agent: $agent, status: "OPEN", requestedBy: $by,
      branch: $branch, baseRef: $baseRef, baseCommit: $base, createdAt: $at,
      acceptanceChecks: $checks,
      history: [ { at: $at, status: "OPEN", note: "created from \($baseRef) @ \($base[0:12])" } ] }' > "$wt/$DIR/$id.json"
  git -C "$wt" add "$DIR/$id.json"
  git -C "$wt" -c user.name="${GIT_AUTHOR_NAME:-wo-bot}" -c user.email="${GIT_AUTHOR_EMAIL:-wo-bot@localhost}" \
      commit -q -m "[$id] Open work order: $title" -m "Agent: $agent. Base: $base."
  echo "$id  branch $branch  base ${base:0:12}  worktree $wt"
}

cmd_list() {
  need_jq
  printf '%-8s %-12s %-5s %-12s %s\n' ID STATUS AGENT BASE TITLE
  for id in $(known_ids); do
    local f; f=$(find_file "$id" 2>/dev/null) || {
      # Only on a branch: read it from there.
      local ref; ref=$(git -C "$ROOT" for-each-ref --format='%(refname)' "refs/heads/wo/$id-*" "refs/remotes/origin/wo/$id-*" | head -1)
      [[ -n $ref ]] || continue
      git -C "$ROOT" show "$ref:$DIR/$id.json" | jq -r '[.id,.status,.agent,.baseCommit[0:12],.title]|@tsv' | awk -F'\t' '{printf "%-8s %-12s %-5s %-12s %s\n",$1,$2,$3,$4,$5}'
      continue; }
    jq -r '[.id,.status,.agent,.baseCommit[0:12],.title]|@tsv' "$f" | awk -F'\t' '{printf "%-8s %-12s %-5s %-12s %s\n",$1,$2,$3,$4,$5}'
  done
}

cmd_show() { need_jq; jq . "$(find_file "${1:?id}")"; }

cmd_status() {
  need_jq
  local id=${1:?id} st=${2:?status} note=${3:-}
  [[ $st =~ ^(OPEN|IN_PROGRESS|IN_REVIEW|VERIFIED|DONE|BLOCKED|CANCELLED)$ ]] || die "bad status $st"
  local f; f=$(find_file "$id")
  local tmp; tmp=$(mktemp)
  jq --arg st "$st" --arg note "$note" --arg at "$(now)" --arg head "$(git -C "$(dirname "$f")" rev-parse HEAD)" \
     '.status=$st | .history += [{at:$at, status:$st, note:$note, headCommit:$head}]' "$f" > "$tmp" && mv "$tmp" "$f"
  local wt; wt=$(git -C "$(dirname "$f")" rev-parse --show-toplevel)
  git -C "$wt" add "$DIR/$id.json"
  git -C "$wt" -c user.name="${GIT_AUTHOR_NAME:-wo-bot}" -c user.email="${GIT_AUTHOR_EMAIL:-wo-bot@localhost}" commit -q -m "[$id] Status $st${note:+: $note}"
  echo "$id -> $st"
}

cmd_close() {
  local id=${1:?id}
  cmd_status "$id" DONE "${2:-closed}"
  local wt="$WT_ROOT/$id"
  [[ -d $wt ]] && git -C "$ROOT" worktree remove "$wt" && echo "worktree $wt removed (branch kept)"
}

# Coordinator restart: nothing lives only in memory. The work order and its commits are on origin/wo/WO-nnnn-*,
# so a fresh checkout can pick the same work order up where it stopped (no new id, no new branch).
cmd_resume() {
  need_jq
  local id=${1:?id}
  git -C "$ROOT" fetch -q origin "+refs/heads/wo/$id-*:refs/remotes/origin/wo/$id-*" 2>/dev/null || true
  local ref; ref=$(git -C "$ROOT" for-each-ref --format='%(refname:short)' "refs/remotes/origin/wo/$id-*" | head -1)
  [[ -n $ref ]] || die "$id not found on origin"
  local branch=${ref#origin/} wt="$WT_ROOT/$id"
  if [[ ! -d $wt ]]; then
    mkdir -p "$WT_ROOT"
    if git -C "$ROOT" show-ref -q --verify "refs/heads/$branch"; then git -C "$ROOT" worktree add -q "$wt" "$branch"
    else
      # Plain add + explicit upstream: --track fails in single-branch or shallow clones.
      git -C "$ROOT" worktree add -q -b "$branch" "$wt" "$ref"
      git -C "$ROOT" config "branch.$branch.remote" origin
      git -C "$ROOT" config "branch.$branch.merge" "refs/heads/$branch"
    fi
  fi
  jq -r '"\(.id) resumed: status \(.status), base \(.baseCommit[0:12]), last step: \(.history[-1].note // .history[-1].status)"' "$wt/$DIR/$id.json"
  echo "worktree $wt  head $(git -C "$wt" rev-parse --short HEAD)"
}

case ${1:-} in
  new) shift; cmd_new "$@" ;;
  list) cmd_list ;;
  show) shift; cmd_show "$@" ;;
  status) shift; cmd_status "$@" ;;
  close) shift; cmd_close "$@" ;;
  resume) shift; cmd_resume "$@" ;;
  *) sed -n '2,14p' "$0"; exit 1 ;;
esac
