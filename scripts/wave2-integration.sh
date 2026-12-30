#!/usr/bin/env bash
# Phase 2 wave 2, part 1 (M05-M07) first integration: use faculty and registration records to schedule a
# class, record attendance and sync the LMS roster. Synthetic data only. Needs GNU date.
#   API=http://localhost:8080/api ./scripts/wave2-integration.sh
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

echo "== Setup: program, curriculum, 4 admitted students, published rosters (run $RUN)"
ADMIN=$(login admin "$ADMIN_PASSWORD"); [[ "$ADMIN" != null && -n "$ADMIN" ]] || { echo "admin login failed"; exit 1; }
call $ADMIN POST /master/campuses "{\"code\":\"XC$RUN\",\"name\":\"Wave 2 Campus\"}"; CAMPUS=$(id)
call $ADMIN POST /master/schools "{\"code\":\"XS$RUN\",\"name\":\"School of Science\",\"campus\":{\"id\":$CAMPUS}}"; SCHOOL=$(id)
call $ADMIN POST /master/departments "{\"code\":\"XD$RUN\",\"name\":\"Physics\",\"school\":{\"id\":$SCHOOL}}"; DEPT=$(id)
call $ADMIN POST /master/programs "{\"code\":\"BS$RUN\",\"name\":\"B.Sc Physics\",\"level\":\"UG\",\"durationYears\":3,\"department\":{\"id\":$DEPT}}"; PROG=$(id)
call $ADMIN POST /master/regulations "{\"code\":\"X26$RUN\",\"name\":\"Regulation 2026\",\"program\":{\"id\":$PROG},\"effectiveFrom\":\"2026-06-01\"}"; REGL=$(id)
course() { call $ADMIN POST /master/courses "{\"code\":\"$1$RUN\",\"title\":\"$2\",\"credits\":4,\"courseType\":\"THEORY\",\"department\":{\"id\":$DEPT}}"; id; }
C1=$(course X1 "Mechanics"); C2=$(course X2 "Calculus"); C3=$(course X3 "Astronomy Elective")
call $ADMIN POST /master/academic-years "{\"code\":\"XY$RUN\",\"startDate\":\"2026-07-01\",\"endDate\":\"2027-06-30\",\"current\":false}"; AY=$(id)
[[ "$C3" =~ ^[0-9]+$ && "$AY" =~ ^[0-9]+$ ]] || { echo "setup failed: $BODY"; exit 1; }
for c in $C1 $C2; do call $ADMIN POST /curriculum/regulations/$REGL/courses "{\"semester\":1,\"courseId\":$c,\"category\":\"CORE\"}"; done
call $ADMIN POST /curriculum/regulations/$REGL/courses "{\"semester\":1,\"courseId\":$C3,\"category\":\"ELECTIVE\"}"
mkuser() { call $ADMIN POST /admin/users "{\"username\":\"$1\",\"password\":\"Wave2@12345\",\"fullName\":\"$2\",\"userType\":\"$3\",\"uniqueId\":\"XE$RUN-$1\",\"departmentId\":$DEPT,\"roles\":[\"$4\"],\"mustChangePassword\":false}"; id; }
F1=$(mkuser f1x$RUN "Dr Farah Ali" FACULTY FACULTY); F2=$(mkuser f2x$RUN "Dr Gopal Nair" FACULTY FACULTY); RG=$(mkuser rgx$RUN "Registrar" STAFF REGISTRAR)
FAC1=$(login f1x$RUN Wave2@12345); FAC2=$(login f2x$RUN Wave2@12345); REG=$(login rgx$RUN Wave2@12345)
SIDS=(); STOK=()
for n in 1 2 3 4; do
  call $ADMIN POST /admissions/applications "{\"fullName\":\"Student $n\",\"email\":\"s$n.x$RUN@applicant.example\",\"programId\":$PROG,\"academicYearId\":$AY}"
  call $ADMIN POST /admissions/applications/$(id)/admit '{"reason":"Wave 2 setup"}'
  SIDS+=($(jq -r .student.studentId <<<"$BODY")); u=$(jq -r .student.username <<<"$BODY"); p=$(jq -r .student.temporaryPassword <<<"$BODY")
  t=$(login "$u" "$p"); STOK+=($(curl -s -X POST "$API/auth/change-password" -H "Authorization: Bearer $t" -H 'Content-Type: application/json' -d "{\"currentPassword\":\"$p\",\"newPassword\":\"Stud$n@Wave2x\"}" | jq -r .accessToken))
done
S1=${SIDS[0]}; S2=${SIDS[1]}; S3=${SIDS[2]}; S4=${SIDS[3]}
offer() { call $ADMIN POST /registration/offerings "{\"courseId\":$1,\"academicYearId\":$AY,\"semester\":1,\"section\":\"A\",\"capacity\":40}"; id; }
O1=$(offer $C1); O2=$(offer $C2); O3=$(offer $C3)
call $ADMIN POST /registration/cohort "{\"programId\":$PROG,\"academicYearId\":$AY,\"semester\":1}"
check "setup: 4 students registered into 2 core courses" "$(jq -r '[.students,.registered]|join("/")' <<<"$BODY")" "4/8"
call $ADMIN POST /registration/offerings/$O1/publish; call $ADMIN POST /registration/offerings/$O2/publish

echo "== M05 Timetable"
call $REG POST /timetable/rooms "{\"code\":\"XR$RUN-S\",\"name\":\"Tutorial room\",\"capacity\":2}"; SMALL=$(id)
call $REG POST /timetable/rooms "{\"code\":\"XR$RUN-L\",\"name\":\"Lecture hall\",\"capacity\":60}"; HALL=$(id)
call $REG POST /timetable/rooms "{\"code\":\"XR$RUN-M\",\"name\":\"Lab\",\"capacity\":30}"; LAB=$(id)
slot() { call $REG POST /timetable/slots "{\"offeringId\":$1,\"facultyId\":$2,\"roomId\":$3,\"dayOfWeek\":$4,\"startTime\":\"$5\",\"endTime\":\"$6\"}"; }
slot $O3 $F1 $HALL 1 09:00 10:00; check "an open (unpublished) roster cannot be scheduled" "$CODE" "409"
slot $O1 $RG $HALL 1 09:00 10:00; check "only faculty can be scheduled to teach" "$CODE" "409"
slot $O1 $F1 $SMALL 1 09:00 10:00; check "a room smaller than the roster is refused" "$CODE $(jq -r '.detail|test("seats 2")' <<<"$BODY")" "409 true"
slot $O1 $F1 $HALL 1 09:00 10:00; SL1=$(id); check "Mechanics scheduled Monday 09:00-10:00 with Dr Farah Ali" "$CODE $(jq -r '.facultyName+" "+.startTime+"-"+.endTime' <<<"$BODY")" "200 Dr Farah Ali 09:00-10:00"
slot $O2 $F1 $LAB 1 09:30 10:30; check "faculty double-booking is refused" "$CODE $(jq -r '.detail|test("faculty member")' <<<"$BODY")" "409 true"
slot $O2 $F2 $HALL 1 09:30 10:30; check "room double-booking is refused" "$CODE $(jq -r '.detail|test("room")' <<<"$BODY")" "409 true"
slot $O2 $F2 $HALL 1 10:00 11:00; SL2=$(id); check "back-to-back class in the same room is allowed" "$CODE" "200"
call $FAC1 GET /timetable/me; check "faculty sees the 1 class they teach" "$(jq length <<<"$BODY")" "1"
call ${STOK[0]} GET /timetable/me; check "student sees both registered classes" "$(jq length <<<"$BODY")" "2"

echo "== M06 Attendance and mentoring"
M1=$(date -d "last monday" +%F); M2=$(date -d "$M1 -7 days" +%F); M3=$(date -d "$M1 -14 days" +%F); M4=$(date -d "$M1 -21 days" +%F)
TUE=$(date -d "$M1 -6 days" +%F); NEXTMON=$(date -d "$M1 +14 days" +%F)
take() { # token date s1 s2 s3 s4
  call $1 POST /attendance/slots/$SL1 "{\"date\":\"$2\",\"entries\":[{\"studentId\":$S1,\"status\":\"$3\"},{\"studentId\":$S2,\"status\":\"$4\"},{\"studentId\":$S3,\"status\":\"$5\"},{\"studentId\":$S4,\"status\":\"$6\"}]}"; }
take $FAC2 $M1 PRESENT PRESENT PRESENT PRESENT; check "another faculty member cannot take this class's attendance" "$CODE" "403"
take $FAC1 $TUE PRESENT PRESENT PRESENT PRESENT; check "attendance refused on a day the class is not scheduled" "$CODE" "409"
take $FAC1 $NEXTMON PRESENT PRESENT PRESENT PRESENT; check "attendance refused for a future date" "$CODE" "409"
call $FAC1 POST /attendance/slots/$SL1 "{\"date\":\"$M1\",\"entries\":[{\"studentId\":$S1,\"status\":\"PRESENT\"}]}"
check "every roster student must be marked" "$CODE $(jq -r '.detail|test("missing")' <<<"$BODY")" "409 true"
call $FAC1 POST /attendance/slots/$SL1 "{\"date\":\"$M1\",\"entries\":[{\"studentId\":$S1,\"status\":\"PRESENT\"},{\"studentId\":$S2,\"status\":\"PRESENT\"},{\"studentId\":$S3,\"status\":\"PRESENT\"},{\"studentId\":$S4,\"status\":\"PRESENT\"},{\"studentId\":$RG,\"status\":\"PRESENT\"}]}"
check "students not on the roster are refused" "$CODE $(jq -r '.detail|test("Not on the roster")' <<<"$BODY")" "409 true"
take $FAC1 $M4 PRESENT ABSENT PRESENT PRESENT
take $FAC1 $M3 PRESENT PRESENT PRESENT ABSENT
take $FAC1 $M2 PRESENT ABSENT EXCUSED PRESENT
take $FAC1 $M1 PRESENT PRESENT LATE PRESENT; check "attendance recorded for 4 Mondays" "$CODE $(jq -c .counts <<<"$BODY")" '200 {"LATE":1,"PRESENT":3}'
take $FAC1 $M1 PRESENT PRESENT PRESENT PRESENT; check "the same class and date cannot be recorded twice" "$CODE" "409"
call $FAC1 GET /attendance/offerings/$O1
pct() { jq -r ".students[]|select(.studentId==$1)|\"\(.percentage) \(.belowThreshold)\"" <<<"$BODY"; }
check "4 classes held" "$(jq .classesHeld <<<"$BODY")" "4"
check "student 2 at 50% is flagged" "$(pct $S2)" "50.00 true"
check "student 4 at exactly 75% is not flagged" "$(pct $S4)" "75.00 false"
check "excused absence is left out and late counts as attended (3/3)" "$(pct $S3)" "100.00 false"
call $REG POST /attendance/mentors "{\"studentId\":$S2,\"mentorId\":$F2}"; check "Dr Gopal Nair assigned as mentor of student 2" "$CODE" "200"
call $REG POST /attendance/mentors "{\"studentId\":$S1,\"mentorId\":$RG}"; check "only faculty can be mentors" "$CODE" "409"
call $FAC2 GET /attendance/mentees
check "mentor sees student 2 flagged in Mechanics at 50%" "$(jq -r ".[]|select(.studentId==$S2)|.flagged|map(.courseCode+\" \"+(.percentage|tostring))|join(\",\")" <<<"$BODY")" "X1$RUN 50.00"
call ${STOK[1]} GET /attendance/me; check "student 2 sees their own shortfall" "$(jq -r ".[]|select(.offeringId==$O1)|.belowThreshold" <<<"$BODY")" "true"
call ${STOK[1]} GET /attendance/offerings/$O1; check "students cannot read the class summary" "$CODE" "403"

echo "== M07 LMS roster sync"
call $REG POST /lms/offerings/$O3/sync; check "an open roster is not synced" "$CODE" "409"
call $REG POST /lms/offerings/$O1/sync
check "first sync adds 4 students and the instructor" "$(jq -r '.lastRun|[.added,.unchanged]|join("/")' <<<"$BODY")" "5/0"
check "LMS course reference names course, year and section" "$(jq -r .externalRef <<<"$BODY")" "LMS-X1$RUN-XY$RUN-A"
call $REG POST /lms/offerings/$O1/sync; check "re-sync changes nothing" "$(jq -r '.lastRun|[.added,.dropped,.unchanged]|join("/")' <<<"$BODY")" "0/0/5"
slot $O1 $F2 $LAB 3 14:00 15:00; SL3=$(id)
call $REG POST /lms/offerings/$O1/sync; check "a second scheduled teacher is added as instructor" "$(jq -r '.lastRun.added' <<<"$BODY")" "1"
call $REG DELETE /timetable/slots/$SL3; check "an unused class can be removed" "$CODE" "204"
call $REG POST /lms/offerings/$O1/sync
check "the removed teacher is dropped, not deleted" "$(jq -r ".lastRun.dropped, (.enrollments[]|select(.userId==$F2)|.status)" <<<"$BODY" | paste -sd' ')" "1 DROPPED"
call $REG DELETE /timetable/slots/$SL1; check "a class with attendance cannot be removed" "$CODE" "409"
call $FAC1 GET /lms/offerings/$O1; check "faculty can read the LMS course with 3 sync runs logged" "$CODE $(jq '.runs|length' <<<"$BODY")" "200 4"
call ${STOK[0]} GET /lms/offerings/$O1; check "students cannot read LMS enrolments" "$CODE" "403"

echo "== Audit"
for t in TIMETABLE_SLOT ATTENDANCE LMS_COURSE; do
  call $ADMIN GET "/audit?entityType=$t&size=200"
  n=$(jq '(.content // .)|length' <<<"$BODY"); [[ $n -gt 0 ]] && ok "audit rows for $t ($n)" || bad "no audit rows for $t"
done
echo
echo "Result: $PASS passed, $FAIL failed"
[[ $FAIL -eq 0 ]]
