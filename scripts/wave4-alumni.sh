#!/usr/bin/env bash
# Phase 2 wave 4 (M19): verify the graduation workflow (clearance on credits, backlogs, fees and library dues, then
# degree conferral with certificate, CGPA and class) and the alumni profile, directory and events that follow.
# Synthetic data only.   API=http://localhost:8080/api ./scripts/wave4-alumni.sh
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
LATER=$(date -d '+30 days' +%F)
TODAY=$(date +%F); LATER=$(date -d '+30 days' +%F); YEAR=$(date -d '+30 days' +%Y)

echo "== Setup (run $RUN)"
ADMIN=$(login admin "$ADMIN_PASSWORD"); [[ "$ADMIN" != null && -n "$ADMIN" ]] || { echo "admin login failed"; exit 1; }
call $ADMIN POST /master/campuses "{\"code\":\"GC$RUN\",\"name\":\"Graduation Campus\"}"; CAMPUS=$(id)
call $ADMIN POST /master/schools "{\"code\":\"GS$RUN\",\"name\":\"School of Commerce\",\"campus\":{\"id\":$CAMPUS}}"; SCHOOL=$(id)
call $ADMIN POST /master/departments "{\"code\":\"GD$RUN\",\"name\":\"Commerce $RUN\",\"school\":{\"id\":$SCHOOL}}"; DEPT=$(id)
call $ADMIN POST /master/programs "{\"code\":\"BC$RUN\",\"name\":\"B.Com\",\"level\":\"UG\",\"durationYears\":3,\"department\":{\"id\":$DEPT}}"; PROG=$(id)
call $ADMIN POST /master/regulations "{\"code\":\"RG$RUN\",\"name\":\"Regulation 2026\",\"program\":{\"id\":$PROG},\"effectiveFrom\":\"2026-06-01\"}"
call $ADMIN POST /master/academic-years "{\"code\":\"GY$RUN\",\"startDate\":\"2026-07-01\",\"endDate\":\"2027-06-30\",\"current\":false}"; AY=$(id)
course() { call $ADMIN POST /master/courses "{\"code\":\"$1$RUN\",\"title\":\"$2\",\"credits\":4,\"courseType\":\"THEORY\",\"department\":{\"id\":$DEPT}}"; id; }
CA=$(course GA "Accounting"); CB=$(course GB "Economics")
[[ "$PROG" =~ ^[0-9]+$ && "$AY" =~ ^[0-9]+$ && "$CB" =~ ^[0-9]+$ ]] || { echo "setup failed: $BODY"; exit 1; }
mkuser() { call $ADMIN POST /admin/users "{\"username\":\"$1\",\"password\":\"Gr@123456\",\"fullName\":\"$2\",\"userType\":\"$3\",\"uniqueId\":\"GU$RUN-$1\",\"departmentId\":$DEPT,\"roles\":[\"$4\"],\"mustChangePassword\":false}"; id; }
mkuser rg$RUN "Registrar" STAFF REGISTRAR >/dev/null; mkuser ao$RUN "Alumni Officer" STAFF ALUMNI_OFFICE >/dev/null; mkuser co$RUN "Controller" STAFF COE >/dev/null
mkuser ev$RUN "Evaluator" FACULTY EVALUATOR >/dev/null; mkuser fi$RUN "Finance" STAFF FINANCE >/dev/null; mkuser li$RUN "Librarian" STAFF LIBRARIAN >/dev/null
REG=$(login rg$RUN Gr@123456); AO=$(login ao$RUN Gr@123456); COE=$(login co$RUN Gr@123456); EVAL=$(login ev$RUN Gr@123456); FIN=$(login fi$RUN Gr@123456); LIB=$(login li$RUN Gr@123456)
SIDS=(); STOK=(); UNAME=(); UPASS=()
for n in 1 2 3 4; do
  call $ADMIN POST /admissions/applications "{\"fullName\":\"Graduate $n $RUN\",\"email\":\"g$n.$RUN@applicant.example\",\"programId\":$PROG,\"academicYearId\":$AY}"
  call $ADMIN POST /admissions/applications/$(id)/admit '{"reason":"Convocation setup"}'
  SIDS+=($(jq -r .student.studentId <<<"$BODY")); u=$(jq -r .student.username <<<"$BODY"); p=$(jq -r .student.temporaryPassword <<<"$BODY"); UNAME+=($u); UPASS+=("Grad$n@Stud2x")
  t=$(login "$u" "$p"); STOK+=($(curl -s -X POST "$API/auth/change-password" -H "Authorization: Bearer $t" -H 'Content-Type: application/json' -d "{\"currentPassword\":\"$p\",\"newPassword\":\"Grad$n@Stud2x\"}" | jq -r .accessToken))
done
S1=${SIDS[0]}; S2=${SIDS[1]}; S3=${SIDS[2]}; S4=${SIDS[3]}
# results: student 1 scores 95 and 85 (CGPA 9.5), student 2 55 and 55 (6.0), student 3 95 and 30 (a fail), student 4 65 and 75 (7.5)
exam() { # course code marks...
  call $COE POST /exams "{\"code\":\"$2$RUN\",\"name\":\"$2 end-semester\",\"courseId\":$1,\"academicYearId\":$AY,\"examDate\":\"2026-12-01\",\"parts\":[{\"partCode\":\"Q1\",\"maxMarks\":100}]}"
  local ex part; ex=$(id); part=$(jq -r '.parts[0].id' <<<"$BODY"); shift 2; local marks=("$@")
  call $COE POST /exams/$ex/registrations "{\"studentIds\":[$S1,$S2,$S3,$S4]}"; local regs=($(jq -r '.[].id' <<<"$BODY")) scr=()
  for i in 0 1 2 3; do
    call $COE POST /exams/$ex/scripts "{\"registrationId\":${regs[$i]},\"barcode\":\"G$RUN-$ex-$i\",\"pageCount\":2}"; local s; s=$(id); scr+=($s)
    call $COE PUT /exams/scripts/$s/segments "{\"segments\":[{\"questionPartId\":$part,\"pageFrom\":1,\"pageTo\":2}]}"
  done
  call $COE POST /exams/scripts/assign "{\"scriptIds\":[${scr[0]},${scr[1]},${scr[2]},${scr[3]}],\"evaluator\":\"ev$RUN\"}"
  for i in 0 1 2 3; do
    call $EVAL GET /exams/scripts/${scr[$i]}; local seg; seg=$(jq -r '.segments[0].id' <<<"$BODY")
    call $EVAL PUT /exams/scripts/${scr[$i]}/marks "{\"marks\":[{\"segmentId\":$seg,\"marks\":${marks[$i]}}]}"
    call $COE POST /exams/scripts/${scr[$i]}/approve '{}'
  done
  call $COE POST /exams/$ex/release '{"reason":"Convocation setup"}'
  call $COE GET "/results?examId=$ex"
}
exam $CA GA 95 55 95 65; check "setup: accounting results published" "$(jq length <<<"$BODY")" "4"
exam $CB GB 85 55 30 75; check "setup: economics results published" "$(jq length <<<"$BODY")" "4"
# fees: every student is invoiced; students 1 to 3 pay, student 4 does not yet
call $FIN POST /finance/structure "{\"programId\":$PROG,\"academicYearId\":$AY,\"semester\":1,\"component\":\"TUITION\",\"amount\":40000}"
call $FIN POST /finance/invoices/generate "{\"programId\":$PROG,\"academicYearId\":$AY,\"semester\":1}"
call $FIN GET "/finance/invoices?programId=$PROG&academicYearId=$AY"; INVS=$(jq -c 'map({(.studentId|tostring): .id})|add' <<<"$BODY")
inv() { jq -r ".\"$1\"" <<<"$INVS"; }
for s in $S1 $S2 $S3; do call $FIN POST /finance/invoices/$(inv $s)/payments "{\"amount\":40000,\"mode\":\"UPI\",\"reference\":\"GUPI$RUN-$s\"}"; done
check "setup: three invoices paid" "$(jq -r .status <<<"$BODY")" "PAID"
# library: student 2 has a book out
call $LIB POST /library/titles "{\"isbn\":\"978$RUN\",\"title\":\"Synthetic Ledger\",\"authors\":\"A Writer\",\"publisher\":\"Synthetic Press\",\"year\":2020}"; T=$(id)
call $LIB POST /library/titles/$T/copies "{\"accessionNo\":\"GL$RUN-1\"}"
call $LIB POST /library/loans "{\"accessionNo\":\"GL$RUN-1\",\"userId\":$S2,\"issuedOn\":\"$TODAY\"}"; LOAN=$(id); check "setup: student 2 borrows a book" "$CODE" "200"

echo "== M19 Convocation and clearance"
call $REG POST /convocation/convocations "{\"title\":\"Convocation $RUN\",\"ceremonyOn\":\"$LATER\",\"minCredits\":8}"; CV=$(id)
check "the registrar opens a convocation" "$CODE $(jq -r '"\(.convNo|test("^CV-")) \(.status)"' <<<"$BODY")" "200 true OPEN"
call $REG POST /convocation/convocations "{\"title\":\"Past\",\"ceremonyOn\":\"2020-01-01\",\"minCredits\":8}"; check "a ceremony date in the past is refused" "$CODE" "409"
call ${STOK[0]} POST /convocation/convocations "{\"title\":\"x\",\"ceremonyOn\":\"$LATER\",\"minCredits\":8}"; check "students cannot open convocations" "$CODE" "403"
call $REG POST /convocation/convocations/$CV/nominate "{\"programId\":$PROG}"; check "the program's 4 active students are nominated" "$(jq -r .nominated <<<"$BODY")" "4"
call $REG POST /convocation/convocations/$CV/nominate "{\"programId\":$PROG}"; check "nominating again adds nobody" "$(jq -r .nominated <<<"$BODY")" "0"
call $REG POST /convocation/convocations/$CV/check
st() { jq -r ".graduands[]|select(.studentId==$1)|$2" <<<"$BODY"; }
check "student 1 is cleared with 8 credits and CGPA 9.50" "$(st $S1 '"\(.status) \(.credits) \(.cgpa)"')" "CLEARED 8.0 9.50"
check "student 2 is held for the library book" "$(st $S2 '"\(.status) \(.holdReasons)"')" "HELD 1 library book(s) not returned"
check "student 3 is held for credits and the backlog" "$(st $S3 '"\(.status) \(.holdReasons)"')" "HELD credits 4 of 8 earned; 1 backlog(s)"
check "student 4 is held for the fee balance" "$(st $S4 '"\(.status) \(.holdReasons)"')" "HELD fee balance 40000.00"
call ${STOK[1]} GET /convocation/me; check "student 2 sees why they are held" "$(jq -r '.[0].holdReasons' <<<"$BODY")" "1 library book(s) not returned"
call ${STOK[1]} GET /convocation/convocations/$CV; check "students cannot read the whole list" "$CODE" "403"
# the dues are cleared
call $LIB POST /library/loans/$LOAN/return "{\"returnedOn\":\"$TODAY\"}"
call $FIN POST /finance/invoices/$(inv $S4)/payments "{\"amount\":40000,\"mode\":\"CARD\",\"reference\":\"GCARD$RUN-4\"}"
call $REG POST /convocation/convocations/$CV/check; check "after returning the book and paying, 3 are cleared and 1 held" "$(jq -r '"\(.clearedCount) \(.heldCount)"' <<<"$BODY")" "3 1"

echo "== M19 Conferral and verification"
call ${STOK[0]} POST /convocation/convocations/$CV/confer; check "students cannot confer degrees" "$CODE" "403"
call $REG POST /convocation/convocations/$CV/confer; check "the convocation is conferred" "$(jq -r .status <<<"$BODY")" "CONFERRED"
check "student 1: first class with distinction" "$(st $S1 '"\(.status) \(.degreeClass)"')" "CONFERRED FIRST_WITH_DISTINCTION"
check "student 2: second class (CGPA 6.00)" "$(st $S2 '"\(.degreeClass) \(.cgpa)"')" "SECOND 6.00"
check "student 4: first class (CGPA 7.50)" "$(st $S4 '"\(.degreeClass) \(.cgpa)"')" "FIRST 7.50"
check "student 3 stays held and gets no certificate" "$(st $S3 '"\(.status) \(.certificateNo)"')" "HELD null"
CERT1=$(st $S1 .certificateNo); check "certificates are numbered by year" "$(grep -cE "^DEG-$YEAR-[0-9]{6}$" <<<"$CERT1")" "1"
call $REG POST /convocation/convocations/$CV/nominate "{\"programId\":$PROG}"; check "a conferred convocation is closed" "$CODE" "409"
out=$(curl -s -w '\n%{http_code}' "$API/convocation/verify/$CERT1"); BODY=${out%$'\n'*}; CODE=${out##*$'\n'}
check "anyone can verify a certificate without signing in" "$CODE $(jq -r '"\(.status) \(.fullName) \(.degreeClass)"' <<<"$BODY")" "200 VALID Graduate 1 $RUN FIRST_WITH_DISTINCTION"
check "verification shows no contact details" "$(jq -r 'has("email")' <<<"$BODY")" "false"
out=$(curl -s -w '\n%{http_code}' "$API/convocation/verify/DEG-1999-000001"); check "an unknown certificate is not found" "${out##*$'\n'}" "404"
call $REG POST /convocation/convocations "{\"title\":\"Next $RUN\",\"ceremonyOn\":\"$LATER\",\"minCredits\":8}"; CV2=$(id)
call $REG POST /convocation/convocations/$CV2/nominate "{\"programId\":$PROG}"; check "graduates are not nominated again; held student 3 moves to the next convocation" "$(jq -r '"\(.nominated) \(.graduands[0].studentId)"' <<<"$BODY")" "1 $S3"

echo "== M19 Alumni"
A1=$(login ${UNAME[0]} ${UPASS[0]}); A2=$(login ${UNAME[1]} ${UPASS[1]}); A4=$(login ${UNAME[3]} ${UPASS[3]}); S3T=$(login ${UNAME[2]} ${UPASS[2]})
call $A1 GET /alumni/me; check "the graduate now has an alumni profile" "$CODE $(jq -r '"\(.graduatedYear) \(.listed)"' <<<"$BODY")" "200 $YEAR false"
call $S3T GET /alumni/me; check "a held student is not an alumnus" "$CODE" "403"
call $A1 PUT /alumni/me '{"email":"g1.'$RUN'@alumni.example","employer":"Synthetic Audit LLP","designation":"Analyst","city":"Pune","listed":true}'; check "the alumnus updates their profile and opts into the directory" "$(jq -r '"\(.employer) \(.listed)"' <<<"$BODY")" "Synthetic Audit LLP true"
call $A2 PUT /alumni/me '{"email":"g2.'$RUN'@alumni.example","employer":"Example Bank","city":"Chennai","listed":false}'
call $A4 GET "/alumni/directory?q=$RUN"; check "alumni see only listed alumni, without email" "$(jq -r '"\(length) \(.[0].employer) \(.[0]|has("email"))"' <<<"$BODY")" "1 Synthetic Audit LLP false"
call $AO GET "/alumni/directory?q=$RUN"; check "the alumni office sees all 3 with contact details" "$(jq -r '"\(length) \(map(select(.email!=null))|length)"' <<<"$BODY")" "3 3"
call $S3T GET /alumni/directory; check "students cannot browse the directory" "$CODE" "403"
call $AO POST /alumni/events "{\"title\":\"Meet $RUN\",\"heldOn\":\"$LATER\",\"venue\":\"Main Hall\",\"capacity\":2}"; EV=$(id); check "the alumni office schedules an event for 2" "$CODE" "200"
call $A1 POST /alumni/events "{\"title\":\"x\",\"heldOn\":\"$LATER\",\"venue\":\"y\",\"capacity\":2}"; check "alumni cannot schedule events" "$CODE" "403"
call $A1 POST /alumni/events/$EV/rsvp; call $A1 POST /alumni/events/$EV/rsvp; check "an alumnus signs up once" "$CODE" "409"
call $A2 POST /alumni/events/$EV/rsvp; check "two are going" "$(jq -r .going <<<"$BODY")" "2"
call $A4 POST /alumni/events/$EV/rsvp; check "a full event takes no more" "$CODE $(jq -r '.detail|test("full")' <<<"$BODY")" "409 true"
call $S3T POST /alumni/events/$EV/rsvp; check "students cannot sign up" "$CODE" "403"
call $AO POST /alumni/events/$EV/cancel; call $A4 POST /alumni/events/$EV/rsvp; check "a cancelled event takes no sign-ups" "$CODE" "409"
call $AO GET /alumni/report
check "report: graduates of $YEAR include 2 employed out of this run's 3" "$(jq -r ".byYear[]|select(.year==$YEAR)|(.employed>=2 and .alumni>=3)" <<<"$BODY")" "true"
call $A1 GET /alumni/report; check "alumni cannot read the report" "$CODE" "403"

echo
echo "Result: $PASS passed, $FAIL failed"
[[ $FAIL -eq 0 ]]
