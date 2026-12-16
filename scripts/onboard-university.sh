#!/usr/bin/env bash
# W06 Onboarding: load a university from a spec file into an ERP environment. Safe to re-run:
# records that already exist (same code or username) are reused, never duplicated.
#   API=http://localhost:8081/api bash scripts/onboard-university.sh ops/onboarding/demo-university.json
set -uo pipefail
SPEC=${1:?usage: onboard-university.sh <spec.json>}
API=${API:-http://localhost:8081/api}
ADMIN=$(curl -s -X POST "$API/auth/login" -H 'Content-Type: application/json' -d "{\"username\":\"admin\",\"password\":\"${ADMIN_PASSWORD:-Admin@123}\"}" | jq -r .accessToken)
[[ -n $ADMIN && $ADMIN != null ]] || { echo "admin login failed"; exit 1; }
CREATED=0; REUSED=0; ERRORS=0
call() { local out; out=$(curl -s -w '\n%{http_code}' -X "$1" "$API$2" -H "Authorization: Bearer $ADMIN" -H 'Content-Type: application/json' ${3:+-d "$3"}); CODE=${out##*$'\n'}; BODY=${out%$'\n'*}; }

# ensure ENTITY CODE JSON -> prints id (reuses an existing record with the same code)
ensure() {
  local entity=$1 code=$2 json=$3
  call GET "/master/$entity"
  local id; id=$(jq -r --arg c "$code" '(if type=="array" then . else (.content // []) end)[] | select(.code==$c) | .id' <<<"$BODY" | head -1)
  if [[ -n $id ]]; then REUSED=$((REUSED+1)); echo "$id"; return; fi
  call POST "/master/$entity" "$json"
  if [[ $CODE == 201 || $CODE == 200 ]]; then CREATED=$((CREATED+1)); jq -r .id <<<"$BODY"
  else ERRORS=$((ERRORS+1)); echo "  ! $entity $code: $CODE $(jq -r .detail <<<"$BODY" 2>/dev/null)" >&2; echo ""; fi
}

declare -A DEPT
CAMPUS=$(ensure campuses "$(jq -r .campus.code "$SPEC")" "$(jq -c .campus "$SPEC")")
while read -r school; do
  SID=$(ensure schools "$(jq -r .code <<<"$school")" "$(jq -c --argjson c "$CAMPUS" '{code,name,campus:{id:$c}}' <<<"$school")")
  while read -r dept; do
    DC=$(jq -r .code <<<"$dept")
    DID=$(ensure departments "$DC" "$(jq -c --argjson s "$SID" '{code,name,school:{id:$s}}' <<<"$dept")"); DEPT[$DC]=$DID
    while read -r p; do [[ -n $p ]] && ensure programs "$(jq -r .code <<<"$p")" "$(jq -c --argjson d "$DID" '. + {department:{id:$d}}' <<<"$p")" >/dev/null; done < <(jq -c '.programs[]?' <<<"$dept")
    while read -r c; do [[ -n $c ]] && ensure courses "$(jq -r .code <<<"$c")" "$(jq -c --argjson d "$DID" '. + {department:{id:$d}}' <<<"$c")" >/dev/null; done < <(jq -c '.courses[]?' <<<"$dept")
  done < <(jq -c '.departments[]' <<<"$school")
done < <(jq -c '.schools[]' "$SPEC")
ensure academic-years "$(jq -r .academicYear.code "$SPEC")" "$(jq -c .academicYear "$SPEC")" >/dev/null

PW=$(jq -r .initialPassword "$SPEC")
call GET /admin/users; EXISTING=$(jq -r '(if type=="array" then . else (.content // []) end)[].username' <<<"$BODY")
mkuser() { # json with department code
  local u; u=$(jq -r .username <<<"$1")
  if grep -qx "$u" <<<"$EXISTING"; then REUSED=$((REUSED+1)); return; fi
  local d; d=${DEPT[$(jq -r .department <<<"$1")]:-null}
  call POST /admin/users "$(jq -c --arg pw "$PW" --argjson d "$d" '{username,password:$pw,fullName,userType,uniqueId,departmentId:$d,roles}' <<<"$1")"
  if [[ $CODE == 201 || $CODE == 200 ]]; then CREATED=$((CREATED+1)); else ERRORS=$((ERRORS+1)); echo "  ! user $u: $CODE $(jq -r .detail <<<"$BODY" 2>/dev/null)" >&2; fi
}
while read -r u; do mkuser "$u"; done < <(jq -c '.users[]' "$SPEC")
N=$(jq -r .students.count "$SPEC"); P=$(jq -r .students.prefix "$SPEC"); UP=$(jq -r .students.uniquePrefix "$SPEC"); SD=$(jq -r .students.department "$SPEC")
for i in $(seq -w 1 "$N"); do
  mkuser "$(jq -nc --arg u "$P$i" --arg id "$UP$i" --arg d "$SD" '{username:$u,fullName:("Demo Student "+$u),userType:"STUDENT",uniqueId:$id,department:$d,roles:["STUDENT"]}')"
done

echo "Onboarding $(jq -r .name "$SPEC"): $CREATED created, $REUSED already present, $ERRORS errors"
[[ $ERRORS -eq 0 ]]
