#!/usr/bin/env bash
# W05 Production Release: prepare -> approve -> deploy (with backup and verification) -> rollback if needed.
#
#   scripts/release.sh prepare  <version> <commit> [previous-version]
#   scripts/release.sh approve  <version> <target> <approver> "<reference>"   target: staging | production
#   scripts/release.sh deploy   <version> <target>
#   scripts/release.sh rollback <version> <target> "<reason>"
#   scripts/release.sh show     <version>
#
# Rules (docs/operating-model/week01-roles-and-authority.md):
#   - Nothing deploys without an approval recorded for that exact version and target.
#   - Production approvals must come from $RELEASE_APPROVER (Ramesh) and cite where he approved.
#   - Every deploy takes a database backup first; a failed verification rolls back automatically.
#
# How a target is reached is configurable, so the same script drives local staging, Docker staging or production:
#   DB_URI        postgres URI used for pg_dump / pg_restore         (default postgresql://erp:erp@localhost:5432/erp)
#   API           base API URL used for health and verification      (default http://localhost:8081/api)
#   JAR_DIR       where erp-backend-<version>.jar files live          (default ./releases)
#   STOP_CMD      stops the running backend
#   START_CMD     starts the backend; {JAR} is replaced by the jar path
#   VERIFY_CMD    verification to run after deploy                    (default scripts/staging-verify.sh)
set -uo pipefail
ROOT=$(git rev-parse --show-toplevel); DIR=$ROOT/ops/releases; mkdir -p "$DIR" "$ROOT/backups"
RELEASE_APPROVER=${RELEASE_APPROVER:-Ramesh}
DB_URI=${DB_URI:-postgresql://erp:erp@localhost:5432/erp}
API=${API:-http://localhost:8081/api}
JAR_DIR=${JAR_DIR:-$ROOT/releases}
STOP_CMD=${STOP_CMD:-"pkill -f 'erp-backend-.*jar'; sleep 3"}
START_CMD=${START_CMD:-"nohup java -jar {JAR} >> backend.log 2>&1 &"}
VERIFY_CMD=${VERIFY_CMD:-"API=$API bash $ROOT/scripts/staging-verify.sh"}
now() { date -u +%Y-%m-%dT%H:%M:%SZ; }
die() { echo "release: $*" >&2; exit 1; }
rec() { echo "$DIR/$1.json"; }
state() { echo "$DIR/state-$1.json"; }
upd() { local f=$1; shift; local t; t=$(mktemp); jq "$@" "$f" > "$t" && mv "$t" "$f"; }
log() { local v=$1 ev=$2 note=${3:-}; upd "$(rec "$v")" --arg at "$(now)" --arg e "$ev" --arg n "$note" '.history += [{at:$at, event:$e, note:$n}]'; echo "[$v] $ev${note:+: $note}"; }
health() { for i in $(seq 1 90); do [[ $(curl -s "${API%/api}/actuator/health" | jq -r .status 2>/dev/null) == UP ]] && return 0; sleep 2; done; return 1; }
start_jar() { local jar="$JAR_DIR/erp-backend-$1.jar"; [[ -f $jar ]] || die "missing $jar"; eval "${START_CMD//\{JAR\}/$jar}"; }

cmd_prepare() {
  local v=${1:?version} commit=${2:?commit} prev=${3:-}
  [[ -f $(rec "$v") ]] && die "$v already prepared"
  local full; full=$(git -C "$ROOT" rev-parse "$commit") || die "unknown commit $commit"
  local pc=""; [[ -n $prev && -f $(rec "$prev") ]] && pc=$(jq -r .commit "$(rec "$prev")")
  local range=${pc:+$pc..}$full
  # Merged PRs if any; otherwise (an unmerged work-order branch) its commits.
  local changes; changes=$(git -C "$ROOT" log --merges --format='%s' "$range" 2>/dev/null | jq -R . | jq -s .)
  [[ $(jq length <<<"$changes") -gt 0 ]] || changes=$(git -C "$ROOT" log --no-merges --format='%h %s' "$range" 2>/dev/null | jq -R . | jq -s .)
  local migrations; migrations=$( { [[ -n $pc ]] && git -C "$ROOT" diff --name-only "$pc" "$full" -- backend/src/main/resources/db/migration || git -C "$ROOT" ls-tree --name-only "$full" backend/src/main/resources/db/migration/; } | xargs -rn1 basename | jq -R . | jq -s .)
  local ci; ci=$(gh api "repos/{owner}/{repo}/commits/$full/check-runs" --jq '[.check_runs[]|select(.name=="build-and-verify")|.conclusion]|first // "none"' 2>/dev/null || echo unknown)
  jq -n --arg v "$v" --arg c "$full" --arg p "$prev" --argjson ch "$changes" --argjson m "$migrations" --arg ci "$ci" --arg at "$(now)" \
    '{version:$v, commit:$c, previousVersion:$p, changes:$ch, migrations:$m, ciOnCommit:$ci, approvals:[], deployments:[],
      history:[{at:$at, event:"PREPARED", note:("commit "+$c[0:12])}]}' > "$(rec "$v")"
  echo "[$v] PREPARED: commit ${full:0:12}, $(jq length <<<"$changes") changes, migrations $(jq -c . <<<"$migrations"), CI $ci"
  [[ $ci == success ]] || echo "  warning: CI on this commit is '$ci'" >&2
}

cmd_approve() {
  local v=${1:?version} target=${2:?target} who=${3:?approver} ref=${4:-}
  [[ -f $(rec "$v") ]] || die "$v not prepared"
  [[ $target =~ ^(staging|production)$ ]] || die "target must be staging or production"
  if [[ $target == production ]]; then
    [[ $who == "$RELEASE_APPROVER" ]] || die "production releases need $RELEASE_APPROVER's approval (got '$who')"
    [[ -n $ref ]] || die "cite where $RELEASE_APPROVER approved (message link or id)"
  fi
  upd "$(rec "$v")" --arg t "$target" --arg w "$who" --arg r "$ref" --arg at "$(now)" '.approvals += [{target:$t, by:$w, reference:$r, at:$at}]'
  log "$v" "APPROVED_FOR_${target^^}" "by $who${ref:+ ($ref)}"
}

cmd_deploy() {
  local v=${1:?version} target=${2:?target}
  local f; f=$(rec "$v"); [[ -f $f ]] || die "$v not prepared"
  jq -e --arg t "$target" '.approvals | any(.target==$t)' "$f" >/dev/null || { log "$v" "DEPLOY_REFUSED" "no approval for $target"; die "$v has no approval for $target"; }
  if [[ $target == production ]]; then
    jq -e --arg a "$RELEASE_APPROVER" '.approvals | any(.target=="production" and .by==$a)' "$f" >/dev/null || die "production approval must be $RELEASE_APPROVER's"
  fi
  local st; st=$(state "$target"); [[ -f $st ]] || echo '{"current":null}' > "$st"
  local cur; cur=$(jq -r '.current // empty' "$st")
  local backup="$ROOT/backups/$target-before-$v-$(date -u +%Y%m%dT%H%M%S).dump"
  pg_dump -Fc -d "$DB_URI" -f "$backup" || die "backup failed; nothing deployed"
  log "$v" "BACKUP" "$(basename "$backup") ($(du -h "$backup" | cut -f1))"
  eval "$STOP_CMD"; start_jar "$v"
  if ! health; then log "$v" "HEALTH_FAILED" "rolling back"; cmd_rollback "$v" "$target" "automatic: health check failed"; return 1; fi
  log "$v" "DEPLOYED_TO_${target^^}" "replaced ${cur:-nothing}"
  if eval "$VERIFY_CMD" > "$ROOT/backups/verify-$target-$v.log" 2>&1; then
    log "$v" "VERIFIED" "$(grep -oE '[0-9]+ passed, [0-9]+ failed' "$ROOT/backups/verify-$target-$v.log" | tail -1)"
  else
    log "$v" "VERIFY_FAILED" "rolling back"; cmd_rollback "$v" "$target" "automatic: verification failed"; return 1
  fi
  upd "$f" --arg t "$target" --arg b "$(basename "$backup")" --arg p "${cur:-}" --arg at "$(now)" '.deployments += [{target:$t, at:$at, replaced:$p, backup:$b, status:"LIVE"}]'
  jq -n --arg c "$v" --arg p "${cur:-}" --arg b "$backup" '{current:$c, previous:$p, rollbackBackup:$b}' > "$st"
}

cmd_rollback() {
  local v=${1:?version} target=${2:?target} reason=${3:-manual}
  local st; st=$(state "$target"); [[ -f $st ]] || die "no deployment state for $target"
  local prev backup
  if [[ $(jq -r .current "$st") == "$v" ]]; then prev=$(jq -r '.previous // empty' "$st"); backup=$(jq -r .rollbackBackup "$st")
  else prev=$(jq -r '.current // empty' "$st"); backup=$(ls -t "$ROOT"/backups/"$target"-before-"$v"-*.dump | head -1); fi
  [[ -n $prev ]] || die "no previous version to roll back to"
  [[ -f $backup ]] || die "backup $backup not found"
  eval "$STOP_CMD"
  pg_restore --clean --if-exists --no-owner -d "$DB_URI" "$backup" 2>/dev/null; pg_restore_rc=$?
  start_jar "$prev"
  health || die "rollback to $prev did not come up; needs a human now"
  log "$v" "ROLLED_BACK_ON_${target^^}" "to $prev, data restored from $(basename "$backup") (pg_restore rc $pg_restore_rc): $reason"
  upd "$(rec "$v")" --arg t "$target" '(.deployments[] | select(.target==$t and .status=="LIVE")).status = "ROLLED_BACK"'
  jq -n --arg c "$prev" '{current:$c, previous:null}' > "$st"
}

case ${1:-} in
  prepare) shift; cmd_prepare "$@" ;;
  approve) shift; cmd_approve "$@" ;;
  deploy) shift; cmd_deploy "$@" ;;
  rollback) shift; cmd_rollback "$@" ;;
  show) jq . "$(rec "${2:?version}")" ;;
  *) sed -n '2,20p' "$0"; exit 1 ;;
esac
