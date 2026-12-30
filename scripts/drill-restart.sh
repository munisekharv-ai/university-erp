#!/usr/bin/env bash
# Week 9 failure-recovery drill: the backend dies while an award release is half processed.
# Checks that after restart the work resumes from the inbox, retries within policy, creates no duplicate
# results, and that a repeated release click creates no duplicate release.
#   API=http://localhost:8081/api bash scripts/drill-restart.sh
#   RESTART_CMD  how to restart the backend (default: docker compose staging restart)
# The backend must run with ERP_FAULT_INJECTION=true (staging does).
set -uo pipefail
API=${API:-http://localhost:8081/api}
BASE=${API%/api}
RESTART_CMD=${RESTART_CMD:-docker compose -p erp-staging -f docker-compose.yml -f docker-compose.staging.yml restart backend}
RUN=D$(printf %07d $(( $(date +%s) % 10000000 ))); PASS=0; FAIL=0
ok() { PASS=$((PASS+1)); echo "  PASS  $*"; }; bad() { FAIL=$((FAIL+1)); echo "  FAIL  $*"; }
check() { [[ "$2" == "$3" ]] && ok "$1" || bad "$1 (expected '$3', got '$2')"; }
call() { local out; out=$(curl -s -w '\n%{http_code}' -X "$2" "$API$3" -H "Authorization: Bearer $1" -H 'Content-Type: application/json' ${4:+-d "$4"}); CODE=${out##*$'\n'}; BODY=${out%$'\n'*}; }
login() { curl -s -X POST "$API/auth/login" -H 'Content-Type: application/json' -d "{\"username\":\"$1\",\"password\":\"$2\"}" | jq -r .accessToken; }
wait_up() { for i in $(seq 1 90); do [[ $(curl -s "$BASE/actuator/health" | jq -r .status 2>/dev/null) == UP ]] && return 0; sleep 2; done; return 1; }

echo "== Setup: exam with 3 approved scripts (synthetic, $RUN)"
ADMIN=$(login admin "${ADMIN_PASSWORD:-Admin@123}")
call $ADMIN POST /master/campuses "{\"code\":\"C$RUN\",\"name\":\"Drill\"}"; C=$(jq .id <<<"$BODY")
call $ADMIN POST /master/schools "{\"code\":\"S$RUN\",\"name\":\"Drill\",\"campus\":{\"id\":$C}}"; S=$(jq .id <<<"$BODY")
call $ADMIN POST /master/departments "{\"code\":\"D$RUN\",\"name\":\"Drill\",\"school\":{\"id\":$S}}"; D=$(jq .id <<<"$BODY")
call $ADMIN POST /master/courses "{\"code\":\"X$RUN\",\"title\":\"Drill course\",\"credits\":3,\"courseType\":\"THEORY\",\"department\":{\"id\":$D}}"; CO=$(jq .id <<<"$BODY")
call $ADMIN POST /master/academic-years "{\"code\":\"Y$RUN\",\"startDate\":\"2026-07-01\",\"endDate\":\"2027-06-30\",\"current\":false}"; AY=$(jq .id <<<"$BODY")
mk() { call $ADMIN POST /admin/users "{\"username\":\"$1\",\"password\":\"Drill@12345\",\"fullName\":\"$1\",\"userType\":\"$2\",\"uniqueId\":\"$1\",\"departmentId\":$D,\"roles\":[\"$3\"],\"mustChangePassword\":false}"; jq .id <<<"$BODY"; }
mk coe$RUN STAFF COE >/dev/null; mk ev$RUN FACULTY EVALUATOR >/dev/null
ST=($(mk s1$RUN STUDENT STUDENT) $(mk s2$RUN STUDENT STUDENT) $(mk s3$RUN STUDENT STUDENT))
COE=$(login coe$RUN Drill@12345); EV=$(login ev$RUN Drill@12345)
call $COE POST /exams "{\"code\":\"E$RUN\",\"name\":\"Drill exam\",\"courseId\":$CO,\"academicYearId\":$AY,\"parts\":[{\"partCode\":\"Q1\",\"maxMarks\":50},{\"partCode\":\"Q2\",\"maxMarks\":50}]}"
EX=$(jq .id <<<"$BODY"); P=($(jq -r '.parts[].id' <<<"$BODY"))
call $COE POST /exams/$EX/registrations "{\"studentIds\":[${ST[0]},${ST[1]},${ST[2]}]}"; R=($(jq -r '.[].id' <<<"$BODY"))
for i in 0 1 2; do
  call $COE POST /exams/$EX/scripts "{\"registrationId\":${R[$i]},\"barcode\":\"B$RUN$i\",\"pageCount\":4}"; SC=$(jq .id <<<"$BODY")
  call $COE PUT /exams/scripts/$SC/segments "{\"segments\":[{\"questionPartId\":${P[0]},\"pageFrom\":1,\"pageTo\":2},{\"questionPartId\":${P[1]},\"pageFrom\":3,\"pageTo\":4}]}"
  call $COE POST /exams/scripts/assign "{\"scriptIds\":[$SC],\"evaluator\":\"ev$RUN\"}"
  call $EV GET /exams/scripts/$SC; G=($(jq -r '.segments[].id' <<<"$BODY"))
  call $EV PUT /exams/scripts/$SC/marks "{\"marks\":[{\"segmentId\":${G[0]},\"marks\":$((30+i))},{\"segmentId\":${G[1]},\"marks\":$((20+i))}]}"
  call $COE POST /exams/scripts/$SC/approve '{}'
done
check "all scripts approved" "$(jq -r .status <<<"$BODY")" "APPROVED"

echo "== Crash in the middle of a release"
call $ADMIN POST /results/fault-injection "{\"studentId\":${ST[1]},\"times\":99}"
check "student 2 will fail until the process dies" "$CODE" "200"
call $COE POST /exams/$EX/release '{"reason":"drill"}'; REL=$(jq .id <<<"$BODY")
check "release created" "$CODE" "201"
call $COE GET /results/releases; before=$(jq -c ".[]|select(.releaseId==$REL)|{status,attempts,resultsCreated}" <<<"$BODY")
echo "        before restart: $before"
check "release is half done (PARTIAL, 2 of 3 results)" "$(jq -r '.status+" "+(.resultsCreated|tostring)' <<<"$before")" "PARTIAL 2"
echo "        restarting backend: $RESTART_CMD"
eval "$RESTART_CMD" >/dev/null 2>&1
sleep 3; wait_up && ok "backend back UP after restart" || bad "backend did not come back"

echo "== Recovery"
ADMIN=$(login admin "${ADMIN_PASSWORD:-Admin@123}"); COE=$(login coe$RUN Drill@12345)
for i in $(seq 1 30); do sleep 2; call $COE GET /results/releases; st=$(jq -r ".[]|select(.releaseId==$REL)|.status" <<<"$BODY"); [[ $st == PROCESSED ]] && break; done
after=$(jq -c ".[]|select(.releaseId==$REL)|{status,attempts,resultsCreated}" <<<"$BODY")
echo "        after restart: $after"
check "work resumed from the inbox and finished" "$(jq -r .status <<<"$after")" "PROCESSED"
att=$(jq -r .attempts <<<"$after"); [[ $att -le 3 ]] && ok "retries stayed within policy ($att of 3 attempts)" || bad "attempts $att exceed policy"
call $COE GET "/results?examId=$EX&includeSuperseded=true"
check "exactly one result per student (no duplicates)" "$(jq length <<<"$BODY") $(jq '[.[].studentId]|unique|length' <<<"$BODY")" "3 3"
call $COE POST /exams/$EX/release '{"reason":"retry click after crash"}'
check "repeating the release creates no duplicate release" "$CODE" "409"
call $COE GET /exams/$EX/releases
check "still exactly one release for the exam" "$(jq length <<<"$BODY")" "1"
call $ADMIN POST /results/fault-injection "{\"studentId\":${ST[1]},\"times\":0}"
echo; echo "Drill: $PASS passed, $FAIL failed"
[[ $FAIL -eq 0 ]]
