#!/usr/bin/env bash
# Phase 2 wave 1 (M01-M04) first integration: admit a student, create the SIS record, apply the
# correct curriculum, and publish a course roster. Synthetic data only.
#   API=http://localhost:8080/api ./scripts/wave1-integration.sh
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

echo "== Setup (synthetic data, run $RUN)"
ADMIN=$(login admin "$ADMIN_PASSWORD"); [[ "$ADMIN" != null && -n "$ADMIN" ]] || { echo "admin login failed"; exit 1; }
call $ADMIN POST /master/campuses "{\"code\":\"WC$RUN\",\"name\":\"Wave 1 Campus\"}"; CAMPUS=$(id)
call $ADMIN POST /master/schools "{\"code\":\"WS$RUN\",\"name\":\"School of Engineering\",\"campus\":{\"id\":$CAMPUS}}"; SCHOOL=$(id)
call $ADMIN POST /master/departments "{\"code\":\"WD$RUN\",\"name\":\"Computer Science\",\"school\":{\"id\":$SCHOOL}}"; DEPT=$(id)
PCODE="BT$RUN"
call $ADMIN POST /master/programs "{\"code\":\"$PCODE\",\"name\":\"B.Tech Computer Science\",\"level\":\"UG\",\"durationYears\":4,\"totalCredits\":160,\"department\":{\"id\":$DEPT}}"; PROG=$(id)
reg() { call $ADMIN POST /master/regulations "{\"code\":\"$1$RUN\",\"name\":\"Regulation $1\",\"program\":{\"id\":$PROG},\"effectiveFrom\":\"$2\"}"; id; }
R22=$(reg R22 2022-06-01); R26=$(reg R26 2026-06-01); R27=$(reg R27 2027-06-01)
course() { call $ADMIN POST /master/courses "{\"code\":\"$1$RUN\",\"title\":\"$2\",\"credits\":$3,\"courseType\":\"THEORY\",\"department\":{\"id\":$DEPT}}"; id; }
C1=$(course W1 "Programming in C" 4); C2=$(course W2 "Engineering Mathematics I" 4); C3=$(course W3 "Design Thinking" 2)
C4=$(course W4 "Data Structures" 4); C5=$(course W5 "Legacy Workshop" 2)
call $ADMIN POST /master/academic-years "{\"code\":\"WY$RUN\",\"startDate\":\"2026-07-01\",\"endDate\":\"2027-06-30\",\"current\":false}"; AY=$(id)
call $ADMIN POST /master/academic-years "{\"code\":\"WO$RUN\",\"startDate\":\"2019-07-01\",\"endDate\":\"2020-06-30\",\"current\":false}"; AY_OLD=$(id)
[[ "$PROG" =~ ^[0-9]+$ && "$R26" =~ ^[0-9]+$ && "$C5" =~ ^[0-9]+$ && "$AY_OLD" =~ ^[0-9]+$ ]] || { echo "master data setup failed: $BODY"; exit 1; }
mkuser() { call $ADMIN POST /admin/users "{\"username\":\"$1\",\"password\":\"Wave1@12345\",\"fullName\":\"$1\",\"userType\":\"$2\",\"uniqueId\":\"WE$RUN-$3\",\"departmentId\":$DEPT,\"roles\":[\"$3\"],\"mustChangePassword\":false}"; }
mkuser adm$RUN STAFF ADMISSIONS; mkuser reg$RUN STAFF REGISTRAR; mkuser fac$RUN FACULTY FACULTY
OFF=$(login adm$RUN Wave1@12345); REG=$(login reg$RUN Wave1@12345); FAC=$(login fac$RUN Wave1@12345)

echo "== M03 Curriculum"
cur() { call $REG POST /curriculum/regulations/$1/courses "{\"semester\":$2,\"courseId\":$3,\"category\":\"$4\"}"; }
cur $R26 1 $C1 CORE; cur $R26 1 $C2 CORE; cur $R26 1 $C3 ELECTIVE; cur $R26 2 $C4 CORE; cur $R22 1 $C5 CORE
call $REG GET /curriculum/regulations/$R26
check "R26 curriculum has 4 courses over 2 semesters" "$(jq -r '[(.courses|length),(.courses|map(.semester)|unique|length)]|join("/")' <<<"$BODY")" "4/2"
cur $R26 1 $C1 CORE; check "a course cannot be added twice to a curriculum" "$CODE" "409"
call $REG GET "/curriculum/in-force?programId=$PROG&academicYearId=$AY"
check "regulation in force for a 2026-27 admission is R26 (not R22, not future R27)" "$(jq -r .code <<<"$BODY")" "R26$RUN"

echo "== M01 Admissions"
apply() { call $OFF POST /admissions/applications "{\"fullName\":\"$1\",\"email\":\"$2.$RUN@applicant.example\",\"programId\":$PROG,\"academicYearId\":${4:-$AY},\"qualifyingScore\":$3}"; id; }
A=$(apply "Asha Rao" asha 91.5); B=$(apply "Bilal Khan" bilal 84); C=$(apply "Chen Li" chen 38); OLD=$(apply "Old Cohort" old 70 $AY_OLD)
call $OFF GET "/admissions/applications?status=SUBMITTED"
check "4 applications submitted with numbers" "$(jq -r "[.[]|select(.programId==$PROG)|.applicationNo|test(\"^APP-W[YO]$RUN-[0-9]{5}$\")]|map(select(.))|length" <<<"$BODY")" "4"
call $OFF POST /admissions/applications/$A/admit '{"reason":"Merit list rank 1"}'
check "admitting creates a student with roll number" "$CODE $(jq -r .status <<<"$BODY") $(jq -r .student.rollNo <<<"$BODY")" "200 ADMITTED $PCODE-26-0001"
SA=$(jq -r .student.studentId <<<"$BODY"); UA=$(jq -r .student.username <<<"$BODY"); PA=$(jq -r .student.temporaryPassword <<<"$BODY")
call $OFF POST /admissions/applications/$B/admit '{"reason":"Merit list rank 2"}'; SB=$(jq -r .student.studentId <<<"$BODY")
call $OFF POST /admissions/applications/$C/reject '{"reason":"Below cut-off"}'
check "rejection is recorded" "$(jq -r '.status+" "+.decisionReason' <<<"$BODY")" "REJECTED Below cut-off"
call $OFF POST /admissions/applications/$A/admit '{"reason":"double click"}'
check "second admit of the same application is refused" "$CODE" "409"
call $REG GET "/students?programId=$PROG"
check "still exactly 2 student records" "$(jq length <<<"$BODY")" "2"
call $OFF POST /admissions/applications/$OLD/admit '{"reason":"test"}'
check "admit refused when no regulation is in force for the year" "$CODE $(jq -r '.detail|test("no regulation")' <<<"$BODY")" "409 true"
call $OFF GET /admissions/applications/$OLD
check "refused admission leaves the application SUBMITTED, no account" "$(jq -r '.status+" "+(.studentId|tostring)' <<<"$BODY")" "SUBMITTED null"
call $FAC POST /admissions/applications/$C/admit '{"reason":"x"}'; check "faculty cannot admit" "$CODE" "403"

echo "== M02 Student Information System"
call $REG GET /students/$SA
check "student record pins program, regulation R26 and semester 1" "$(jq -r '[.programCode,.regulationCode,(.currentSemester|tostring),.status]|join(" ")' <<<"$BODY")" "$PCODE R26$RUN 1 ACTIVE"
check "record shows the semester 1 curriculum (2 core, 1 elective)" "$(jq -r '[.curriculum[]|.category]|sort|join(",")' <<<"$BODY")" "CORE,CORE,ELECTIVE"
STU=$(login "$UA" "$PA")
call $STU GET /students/me; check "new student must change the temporary password first" "$CODE" "403"
NEWP="Asha@Wave1$RUN"
STU=$(curl -s -X POST "$API/auth/change-password" -H "Authorization: Bearer $STU" -H 'Content-Type: application/json' -d "{\"currentPassword\":\"$PA\",\"newPassword\":\"$NEWP\"}" | jq -r .accessToken)
call $STU GET /students/me; check "student sees own record after changing password" "$CODE $(jq -r .studentId <<<"$BODY")" "200 $SA"
call $STU GET /students/$SB; check "student cannot open another student's record" "$CODE" "403"

echo "== M04 Course registration"
offer() { call $REG POST /registration/offerings "{\"courseId\":$1,\"academicYearId\":$AY,\"semester\":1,\"section\":\"$2\",\"capacity\":$3}"; id; }
O1A=$(offer $C1 A 1); O1B=$(offer $C1 B 5); O2=$(offer $C2 A 2); O3=$(offer $C3 A 5)
call $REG POST /registration/cohort "{\"programId\":$PROG,\"academicYearId\":$AY,\"semester\":1}"
check "cohort registration: 2 students, 4 core registrations, none unplaced" "$(jq -r '[.students,.registered,(.unplaced|length)]|join("/")' <<<"$BODY")" "2/4/0"
call $REG POST /registration/cohort "{\"programId\":$PROG,\"academicYearId\":$AY,\"semester\":1}"
check "re-running registers nothing new" "$(jq -r '[.registered,.alreadyRegistered]|join("/")' <<<"$BODY")" "0/4"
call $REG GET /registration/offerings/$O1A/roster; A1=$(jq '.students|length' <<<"$BODY")
call $REG GET /registration/offerings/$O1B/roster; B1=$(jq '.students|length' <<<"$BODY")
check "full section A overflows to section B (capacity respected)" "$A1/$B1" "1/1"
call $REG GET /registration/offerings/$O3/roster; check "electives are not auto-registered" "$(jq '.students|length' <<<"$BODY")" "0"
call $REG GET /students/$SA; check "student record lists 2 registrations" "$(jq '.registrations|length' <<<"$BODY")" "2"
call $REG POST /registration/offerings/$O2/publish
check "roster published with 2 students and their regulation" "$(jq -r '[.status,(.students|length|tostring),(.students[0].regulationCode)]|join(" ")' <<<"$BODY")" "PUBLISHED 2 R26$RUN"
call $REG POST /registration/offerings/$O2/publish; check "publishing twice is refused" "$CODE" "409"
call $REG POST /registration/offerings/$O3/publish; check "an empty roster cannot be published" "$CODE" "409"

echo "== Late admission after the roster is frozen"
D=$(apply "Dev Patel" dev 77); call $OFF POST /admissions/applications/$D/admit '{"reason":"Waitlist"}'
check "late student gets the next roll number" "$(jq -r .student.rollNo <<<"$BODY")" "$PCODE-26-0003"
call $REG POST /registration/cohort "{\"programId\":$PROG,\"academicYearId\":$AY,\"semester\":1}"
check "late student placed in open C1 section; frozen C2 roster reported, not changed" \
  "$(jq -r '[.registered, (.unplaced|length), .unplaced[0].reason]|join("/")' <<<"$BODY")" "1/1/no open section with free capacity"
call $REG GET /registration/offerings/$O2/roster; check "published roster still has 2 students" "$(jq '.students|length' <<<"$BODY")" "2"
call $FAC GET /registration/offerings/$O2/roster; check "faculty can read the published roster" "$CODE" "200"
call $STU GET /registration/offerings/$O2/roster; check "students cannot read rosters" "$CODE" "403"

echo "== Audit"
for t in ADMISSION_APPLICATION STUDENT_PROFILE CURRICULUM_COURSE COURSE_OFFERING; do
  call $ADMIN GET "/audit?entityType=$t&size=200"
  n=$(jq '(.content // .)|length' <<<"$BODY"); [[ $n -gt 0 ]] && ok "audit rows for $t ($n)" || bad "no audit rows for $t"
done

echo
echo "Result: $PASS passed, $FAIL failed"
[[ $FAIL -eq 0 ]]
