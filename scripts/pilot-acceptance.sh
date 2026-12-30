#!/usr/bin/env bash
# M08 -> M09 pilot acceptance tests (AT1-AT8) against a running backend, using synthetic records.
# Needs: curl, jq. The backend must run with ERP_FAULT_INJECTION=true for AT7
# (and ERP_RESULTS_RETRY_MS=5000 to keep the retry wait short).
#   API=http://localhost:8080/api ADMIN_PASSWORD=Admin@123 ./scripts/pilot-acceptance.sh
set -uo pipefail
API=${API:-http://localhost:8080/api}
ADMIN_PASSWORD=${ADMIN_PASSWORD:-Admin@123}
RUN=$(printf %07d $(( $(date +%s) % 10000000 )))   # unique for about 115 days, so daily runs never reuse names
PASS=0; FAIL=0

ok()   { PASS=$((PASS+1)); echo "  PASS  $*"; }
bad()  { FAIL=$((FAIL+1)); echo "  FAIL  $*"; }
check() { local desc=$1 actual=$2 expected=$3; [[ "$actual" == "$expected" ]] && ok "$desc" || bad "$desc (expected '$expected', got '$actual')"; }

# call TOKEN METHOD PATH [JSON]  -> prints body, sets CODE
call() {
  local tok=$1 m=$2 p=$3 body=${4:-}
  local out; out=$(curl -s -w '\n%{http_code}' -X "$m" "$API$p" -H "Authorization: Bearer $tok" -H 'Content-Type: application/json' ${body:+-d "$body"})
  CODE=${out##*$'\n'}; BODY=${out%$'\n'*}
}
login() { curl -s -X POST "$API/auth/login" -H 'Content-Type: application/json' -d "{\"username\":\"$1\",\"password\":\"$2\"}" | jq -r .accessToken; }

echo "== Setup (synthetic data, run $RUN)"
ADMIN=$(login admin "$ADMIN_PASSWORD"); [[ "$ADMIN" != null && -n "$ADMIN" ]] || { echo "admin login failed"; exit 1; }
call $ADMIN POST /master/campuses "{\"code\":\"C$RUN\",\"name\":\"Pilot Campus\"}"; CAMPUS=$(jq .id <<<"$BODY")
call $ADMIN POST /master/schools "{\"code\":\"S$RUN\",\"name\":\"School of Engineering\",\"campus\":{\"id\":$CAMPUS}}"; SCHOOL=$(jq .id <<<"$BODY")
call $ADMIN POST /master/departments "{\"code\":\"D$RUN\",\"name\":\"Computer Science\",\"school\":{\"id\":$SCHOOL}}"; DEPT=$(jq .id <<<"$BODY")
call $ADMIN POST /master/courses "{\"code\":\"CS$RUN\",\"title\":\"Data Structures\",\"credits\":4,\"courseType\":\"THEORY\",\"department\":{\"id\":$DEPT}}"; COURSE=$(jq .id <<<"$BODY")
call $ADMIN POST /master/academic-years "{\"code\":\"AY$RUN\",\"startDate\":\"2026-07-01\",\"endDate\":\"2027-06-30\",\"current\":false}"; AY=$(jq .id <<<"$BODY")
[[ "$COURSE" =~ ^[0-9]+$ && "$AY" =~ ^[0-9]+$ ]] || { echo "master data setup failed: $BODY"; exit 1; }

mkuser() { # username type role uniqueId
  call $ADMIN POST /admin/users "{\"username\":\"$1\",\"password\":\"Pilot@12345\",\"fullName\":\"$1\",\"userType\":\"$2\",\"uniqueId\":\"$4\",\"departmentId\":$DEPT,\"roles\":[\"$3\"],\"mustChangePassword\":false}"
  jq .id <<<"$BODY"
}
mkuser coe$RUN STAFF COE E$RUN-1 >/dev/null
mkuser eval$RUN FACULTY EVALUATOR E$RUN-2 >/dev/null
S1=$(mkuser stu$RUN-1 STUDENT STUDENT U$RUN-1); S2=$(mkuser stu$RUN-2 STUDENT STUDENT U$RUN-2); S3=$(mkuser stu$RUN-3 STUDENT STUDENT U$RUN-3)
COE=$(login coe$RUN Pilot@12345); EVAL=$(login eval$RUN Pilot@12345); STU1=$(login stu$RUN-1 Pilot@12345)

call $COE POST /exams "{\"code\":\"ES$RUN\",\"name\":\"Data Structures end-semester\",\"courseId\":$COURSE,\"academicYearId\":$AY,\"examDate\":\"2026-12-01\",
  \"parts\":[{\"partCode\":\"Q1a\",\"maxMarks\":10},{\"partCode\":\"Q1b\",\"maxMarks\":10},{\"partCode\":\"Q2\",\"maxMarks\":20},{\"partCode\":\"Q3\",\"maxMarks\":20}]}"
check "COE creates exam with 4 question parts" "$CODE $(jq '.parts|length' <<<"$BODY")" "201 4"
EXAM=$(jq .id <<<"$BODY"); PARTS=($(jq -r '.parts[].id' <<<"$BODY"))
call $COE POST /exams/$EXAM/registrations "{\"studentIds\":[$S1,$S2,$S3]}"
REGS=($(jq -r '.[].id' <<<"$BODY")); check "3 students registered" "${#REGS[@]}" "3"

SCRIPTS=()
for i in 0 1 2; do
  call $COE POST /exams/$EXAM/scripts "{\"registrationId\":${REGS[$i]},\"barcode\":\"BC$RUN-$i\",\"pageCount\":8}"
  SID=$(jq .id <<<"$BODY"); SCRIPTS+=($SID)
  call $COE PUT /exams/scripts/$SID/segments "{\"segments\":[{\"questionPartId\":${PARTS[0]},\"pageFrom\":1,\"pageTo\":2},{\"questionPartId\":${PARTS[1]},\"pageFrom\":3,\"pageTo\":3},{\"questionPartId\":${PARTS[2]},\"pageFrom\":4,\"pageTo\":5},{\"questionPartId\":${PARTS[3]},\"pageFrom\":6,\"pageTo\":8}]}"
done
check "scripts scanned and segmented" "$(jq -r .status <<<"$BODY")" "SEGMENTED"
call $COE POST /exams/scripts/assign "{\"scriptIds\":[${SCRIPTS[0]},${SCRIPTS[1]},${SCRIPTS[2]}],\"evaluator\":\"eval$RUN\"}"
check "scripts assigned to evaluator" "$(jq -r '[.[].status]|unique|join(",")' <<<"$BODY")" "ASSIGNED"

mark() { # script q1a q1b q2 q3
  call $EVAL GET /exams/scripts/$1; local seg=($(jq -r '.segments[].id' <<<"$BODY"))
  call $EVAL PUT /exams/scripts/$1/marks "{\"marks\":[{\"segmentId\":${seg[0]},\"marks\":$2},{\"segmentId\":${seg[1]},\"marks\":$3},{\"segmentId\":${seg[2]},\"marks\":$4},{\"segmentId\":${seg[3]},\"marks\":$5}]}"
}
call $EVAL PUT /exams/scripts/${SCRIPTS[0]}/marks '{"marks":[]}'
call $EVAL GET /exams/scripts/${SCRIPTS[0]}; SEG0=$(jq '.segments[0].id' <<<"$BODY")
call $EVAL PUT /exams/scripts/${SCRIPTS[0]}/marks "{\"marks\":[{\"segmentId\":$SEG0,\"marks\":11}]}"
check "marks above the part maximum are refused" "$CODE" "409"
mark ${SCRIPTS[0]} 9 8 15 17     # 49/60 = 81.67% -> A+
mark ${SCRIPTS[1]} 5 4 8 7       # 24/60 = 40%    -> P
check "evaluated script" "$(jq -r .status <<<"$BODY")" "EVALUATED"

echo "== AT1 approval snapshot"
call $EVAL POST /exams/scripts/${SCRIPTS[0]}/approve '{}'
check "evaluator cannot approve marks" "$CODE" "403"
call $COE POST /exams/scripts/${SCRIPTS[0]}/approve '{}'
check "AT1 approved marks stored as version 1, total 49" "$(jq -r '.status+" v"+(.approvals[0].version|tostring)+" "+(.approvals[0].totalMarks|tostring)' <<<"$BODY")" "APPROVED v1 49.00"
call $COE POST /exams/scripts/${SCRIPTS[1]}/approve '{}'

echo "== AT2 release blocked while any script is unapproved"
call $COE POST /exams/$EXAM/release '{}'
check "AT2 release refused" "$CODE" "409"
echo "        $(jq -r .detail <<<"$BODY")"
call $COE GET "/results?examId=$EXAM"
check "AT2 nothing reached M09" "$(jq length <<<"$BODY")" "0"

mark ${SCRIPTS[2]} 10 10 19 18   # 57/60 = 95% -> O
call $COE POST /exams/scripts/${SCRIPTS[2]}/approve '{}'

echo "== AT3 + AT7 release with one injected failure"
call $ADMIN POST /results/fault-injection "{\"studentId\":$S3,\"times\":1}"
check "fault injection armed for student 3" "$CODE" "200"
call $COE POST /exams/$EXAM/release '{"reason":"Initial publication"}'
check "AT3 release 1 created for 3 students" "$CODE $(jq -r '.releaseNo|tostring' <<<"$BODY") $(jq -r .students <<<"$BODY")" "201 1 3"
REL1=$(jq .id <<<"$BODY")
call $COE GET "/results?examId=$EXAM"
check "AT7 other students' results created despite the failure" "$(jq length <<<"$BODY")" "2"
call $COE GET /results/releases
check "AT7 release marked PARTIAL with the error logged" "$(jq -r ".[]|select(.releaseId==$REL1)|.status+\" \"+(.errors|length|tostring)" <<<"$BODY")" "PARTIAL 1"
echo "        waiting for automatic retry..."
for i in $(seq 1 45); do sleep 2; call $COE GET /results/releases; st=$(jq -r ".[]|select(.releaseId==$REL1)|.status" <<<"$BODY"); [[ $st == PROCESSED ]] && break; done
check "AT7 retry within policy recovered the release" "$st $(jq -r ".[]|select(.releaseId==$REL1)|.attempts" <<<"$BODY")" "PROCESSED 2"
call $COE GET "/results?examId=$EXAM"
check "AT3 one result per student, version 1" "$(jq -r '[.[].version]|join(",")' <<<"$BODY")" "1,1,1"
check "AT3 grades A+, P, O" "$(jq -r '[.[].grade]|join(",")' <<<"$BODY")" "A+,P,O"
R1=$(jq ".[]|select(.studentId==$S1)|.id" <<<"$BODY")

echo "== AT4 duplicate delivery is a no-op"
call $COE POST /results/releases/$REL1/process; call $COE POST /results/releases/$REL1/process
check "AT4 replay returns PROCESSED" "$(jq -r .status <<<"$BODY")" "PROCESSED"
call $COE GET "/results?examId=$EXAM&includeSuperseded=true"
check "AT4 still exactly 3 results" "$(jq length <<<"$BODY")" "3"

call $COE POST /exams/$EXAM/release '{"reason":"accidental second click"}'
check "AT4 releasing again with no changes is refused (no duplicate release)" "$CODE" "409"

echo "== AT5 traceability"
call $COE GET /results/$R1/trace
check "AT5 trace reaches release 1 and approval v1" "$(jq -r '"r"+(.release.releaseNo|tostring)+" v"+(.approval.version|tostring)' <<<"$BODY")" "r1 v1"
TRACE_SEGS=$(jq -r '[.parts[].segmentId]|join(",")' <<<"$BODY")
call $COE GET /exams/scripts/${SCRIPTS[0]}
check "AT5 trace lists the exact answer segments of the script" "$TRACE_SEGS" "$(jq -r '[.segments[].id]|join(",")' <<<"$BODY")"
call $STU1 GET /results/$R1/trace;  check "student can trace own result" "$CODE" "200"
call $STU1 GET "/results/students/$S2"; check "student cannot open another student's record" "$CODE" "403"

echo "== AT6 revaluation creates result version 2"
call $COE POST /exams/scripts/${SCRIPTS[0]}/reopen '{"reason":"Revaluation request RV-1"}'
mark ${SCRIPTS[0]} 10 9 18 19    # 56/60 = 93.33% -> O
call $COE POST /exams/scripts/${SCRIPTS[0]}/approve '{"reason":"Revaluation RV-1"}'
check "approved marks version 2" "$(jq -r '[.approvals[].version]|join(",")' <<<"$BODY")" "1,2"
call $COE POST /exams/$EXAM/release '{"reason":"Revaluation outcome"}'
REL2=$(jq .id <<<"$BODY"); sleep 1
call $COE GET "/results?examId=$EXAM&includeSuperseded=true"
check "AT6 student 1 has v1 SUPERSEDED and v2 CURRENT (grade O)" \
  "$(jq -r "[.[]|select(.studentId==$S1)|(.version|tostring)+\":\"+.status+\":\"+.grade]|join(\",\")" <<<"$BODY")" "1:SUPERSEDED:A+,2:CURRENT:O"
check "AT6 other students unchanged" "$(jq "[.[]|select(.studentId!=$S1)]|length" <<<"$BODY")" "2"
call $COE GET /results/$R1/trace
check "AT6 version 1 stays readable" "$(jq -r '.status+" "+.grade' <<<"$BODY")" "SUPERSEDED A+"

echo "== REQ-0001 result summary"
call $COE GET "/results/summary?examId=$EXAM"
check "summary counts current results only (3 students)" "$(jq -r '.students' <<<"$BODY")" "3"
check "summary passed + failed = students" "$(jq -r '.passed + .failed' <<<"$BODY")" "3"
check "summary grade counts add up to students" "$(jq -r '[.grades[].count]|add' <<<"$BODY")" "3"
check "summary has revalued grade O for student 1" "$(jq -r '[.grades[]|select(.grade=="O")]|length' <<<"$BODY")" "1"
call $STU1 GET "/results/summary?examId=$EXAM"; check "student cannot open the summary" "$CODE" "403"

echo "== AT8 audit trail"
for t in EXAM ANSWER_SCRIPT STUDENT_RESULT; do
  call $ADMIN GET "/audit?entityType=$t&size=200"
  n=$(jq '(.content // .)|length' <<<"$BODY"); [[ $n -gt 0 ]] && ok "AT8 audit rows for $t ($n)" || bad "AT8 no audit rows for $t"
done

call $STU1 GET /results/me
check "student record shows SGPA for 4 credits" "$(jq -r '.sgpa[0].credits|tostring' <<<"$BODY")" "4.0"

echo
echo "Result: $PASS passed, $FAIL failed"
[[ $FAIL -eq 0 ]]
