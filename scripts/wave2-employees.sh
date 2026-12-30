#!/usr/bin/env bash
# Phase 2 wave 2 (M11): verify employee records and their link to scheduling (M05). Synthetic data only.
#   API=http://localhost:8080/api ./scripts/wave2-employees.sh
set -uo pipefail
API=${API:-http://localhost:8080/api}
ADMIN_PASSWORD=${ADMIN_PASSWORD:-Admin@123}
RUN=$(printf %07d $(( $(date +%s) % 10000000 )))   # unique for about 115 days, so daily runs never reuse names
PASS=0; FAIL=0
ok()   { PASS=$((PASS+1)); echo "  PASS  $*"; }
bad()  { FAIL=$((FAIL+1)); echo "  FAIL  $*"; }
check() { local desc=$1 actual=$2 expected=$3; [[ "$actual" == "$expected" ]] && ok "$desc" || bad "$desc (expected '$expected', got '$actual')"; }
call() {
  local tok=$1 m=$2 p=$3 body=${4:-}
  local out; out=$(curl -s -w '\n%{http_code}' -X "$m" "$API$p" -H "Authorization: Bearer $tok" -H 'Content-Type: application/json' ${body:+-d "$body"})
  CODE=${out##*$'\n'}; BODY=${out%$'\n'*}
}
login() { curl -s -X POST "$API/auth/login" -H 'Content-Type: application/json' -d "{\"username\":\"$1\",\"password\":\"$2\"}" | jq -r .accessToken; }
id() { jq -r .id <<<"$BODY"; }

echo "== Setup (run $RUN)"
ADMIN=$(login admin "$ADMIN_PASSWORD"); [[ "$ADMIN" != null && -n "$ADMIN" ]] || { echo "admin login failed"; exit 1; }
call $ADMIN POST /master/campuses "{\"code\":\"HC$RUN\",\"name\":\"HR Campus\"}"; CAMPUS=$(id)
call $ADMIN POST /master/schools "{\"code\":\"HS$RUN\",\"name\":\"School of Arts\",\"campus\":{\"id\":$CAMPUS}}"; SCHOOL=$(id)
call $ADMIN POST /master/departments "{\"code\":\"HD$RUN\",\"name\":\"History\",\"school\":{\"id\":$SCHOOL}}"; DEPT=$(id)
call $ADMIN POST /master/programs "{\"code\":\"BA$RUN\",\"name\":\"B.A. History\",\"level\":\"UG\",\"durationYears\":3,\"department\":{\"id\":$DEPT}}"; PROG=$(id)
call $ADMIN POST /master/regulations "{\"code\":\"H26$RUN\",\"name\":\"Regulation 2026\",\"program\":{\"id\":$PROG},\"effectiveFrom\":\"2026-06-01\"}"; REGL=$(id)
call $ADMIN POST /master/courses "{\"code\":\"H1$RUN\",\"title\":\"Ancient History\",\"credits\":4,\"courseType\":\"THEORY\",\"department\":{\"id\":$DEPT}}"; C1=$(id)
call $ADMIN POST /master/academic-years "{\"code\":\"HY$RUN\",\"startDate\":\"2026-07-01\",\"endDate\":\"2027-06-30\",\"current\":false}"; AY=$(id)
[[ "$C1" =~ ^[0-9]+$ && "$AY" =~ ^[0-9]+$ ]] || { echo "setup failed: $BODY"; exit 1; }
mkuser() { call $ADMIN POST /admin/users "{\"username\":\"$1\",\"password\":\"Hr@123456\",\"fullName\":\"$2\",\"userType\":\"$3\",\"uniqueId\":\"HU$RUN-$1\",\"departmentId\":$DEPT,\"roles\":[\"$4\"],\"mustChangePassword\":false}"; id; }
HRU=$(mkuser hr$RUN "HR Officer" STAFF HR); P1=$(mkuser p1h$RUN "Dr Irfan Shah" FACULTY FACULTY); P2=$(mkuser p2h$RUN "Dr Jaya Menon" FACULTY FACULTY)
ST=$(mkuser st$RUN "Not Staff" STUDENT STUDENT)
HR=$(login hr$RUN Hr@123456); PR1=$(login p1h$RUN Hr@123456); PR2=$(login p2h$RUN Hr@123456)
# a published roster to schedule against
call $ADMIN POST /curriculum/regulations/$REGL/courses "{\"semester\":1,\"courseId\":$C1,\"category\":\"CORE\"}"
call $ADMIN POST /admissions/applications "{\"fullName\":\"History Student\",\"email\":\"h.$RUN@applicant.example\",\"programId\":$PROG,\"academicYearId\":$AY}"
call $ADMIN POST /admissions/applications/$(id)/admit '{"reason":"HR setup"}'
call $ADMIN POST /registration/offerings "{\"courseId\":$C1,\"academicYearId\":$AY,\"semester\":1,\"section\":\"A\",\"capacity\":30}"; O1=$(id)
call $ADMIN POST /registration/cohort "{\"programId\":$PROG,\"academicYearId\":$AY,\"semester\":1}"; call $ADMIN POST /registration/offerings/$O1/publish
call $ADMIN POST /timetable/rooms "{\"code\":\"HR$RUN\",\"name\":\"Seminar room\",\"capacity\":30}"; ROOM=$(id)

echo "== M11 Employee records"
emp() { call $HR POST /hr/employees "{\"userId\":$1,\"employeeNo\":\"$2\",\"departmentId\":$DEPT,\"designation\":\"$3\",\"employmentType\":\"$4\",\"joinedOn\":\"$5\"}"; }
emp $P1 "EMP$RUN-1" "Associate Professor" PERMANENT 2019-07-01; check "employee record created for faculty" "$CODE $(jq -r '.employeeNo+" "+.status' <<<"$BODY")" "200 EMP$RUN-1 ACTIVE"
emp $P2 "EMP$RUN-1" "Assistant Professor" CONTRACT 2024-07-01; check "employee number must be unique" "$CODE" "409"
emp $P2 "EMP$RUN-2" "Assistant Professor" CONTRACT 2024-07-01; check "second faculty member recorded" "$CODE" "200"
emp $P1 "EMP$RUN-3" "Professor" PERMANENT 2020-01-01; check "one record per account" "$CODE" "409"
emp $ST "EMP$RUN-4" "Clerk" CONTRACT 2025-01-01; check "student accounts cannot have employee records" "$CODE" "409"
emp $HRU "EMP$RUN-5" "HR Officer" PERMANENT 2018-01-01; check "staff can have employee records" "$CODE" "200"
call $PR1 POST /hr/employees "{\"userId\":$P2,\"employeeNo\":\"X$RUN\",\"departmentId\":$DEPT,\"designation\":\"x\",\"employmentType\":\"PERMANENT\",\"joinedOn\":\"2020-01-01\"}"
check "faculty cannot create employee records" "$CODE" "403"
call $PR1 GET /hr/employees/me; check "an employee sees their own record" "$CODE $(jq -r .designation <<<"$BODY")" "200 Associate Professor"
call $PR1 GET /hr/employees/$P2; check "an employee cannot open someone else's record" "$CODE" "403"
call $HR GET "/hr/employees?departmentId=$DEPT"; check "department list has 3 employees" "$(jq length <<<"$BODY")" "3"

echo "== M11 and M05: status controls scheduling"
slot() { call $ADMIN POST /timetable/slots "{\"offeringId\":$O1,\"facultyId\":$1,\"roomId\":$ROOM,\"dayOfWeek\":$2,\"startTime\":\"09:00\",\"endTime\":\"10:00\"}"; }
call $HR POST /hr/employees/$P2/status '{"status":"ON_LEAVE"}'; check "faculty member put on leave" "$(jq -r .status <<<"$BODY")" "ON_LEAVE"
slot $P2 2; check "a faculty member on leave cannot be scheduled" "$CODE $(jq -r '.detail|test("ON_LEAVE")' <<<"$BODY")" "409 true"
call $HR POST /hr/employees/$P2/status '{"status":"ACTIVE"}'; slot $P2 2; check "back from leave, they can be scheduled" "$CODE" "200"
slot $P1 3; check "active faculty scheduled" "$CODE" "200"
call $HR POST /hr/employees/$P1/exit '{"exitedOn":"2010-01-01","reason":"test"}'; check "exit before joining is refused" "$CODE" "409"
call $HR POST /hr/employees/$P1/exit '{"exitedOn":"2026-12-31","reason":"Resigned"}'
check "exit lists the classes that need a new teacher" "$(jq -r '[.status, (.classesToReassign|length), .classesToReassign[0].courseCode]|join(" ")' <<<"$BODY")" "EXITED 1 H1$RUN"
call $HR POST /hr/employees/$P1/status '{"status":"ACTIVE"}'; check "an exited record is final" "$CODE" "409"
call $HR POST /hr/employees/$P1/exit '{"exitedOn":"2027-01-31","reason":"again"}'; check "cannot exit twice" "$CODE" "409"
slot $P1 4; check "an exited faculty member cannot be scheduled" "$CODE $(jq -r '.detail|test("EXITED")' <<<"$BODY")" "409 true"

echo "== Audit"
call $ADMIN GET "/audit?entityType=EMPLOYEE_RECORD&size=200"
n=$(jq '(.content // .)|length' <<<"$BODY"); [[ $n -gt 0 ]] && ok "audit rows for EMPLOYEE_RECORD ($n)" || bad "no audit rows for EMPLOYEE_RECORD"
echo
echo "Result: $PASS passed, $FAIL failed"
[[ $FAIL -eq 0 ]]
