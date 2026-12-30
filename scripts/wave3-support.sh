#!/usr/bin/env bash
# Phase 2 wave 3 (M15): verify grievance routing, confidentiality, appeals and counselling. Synthetic data only.
#   API=http://localhost:8080/api ./scripts/wave3-support.sh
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
has() { jq "map(select(.id==$1))|length" <<<"$BODY"; }

echo "== Setup (run $RUN)"
ADMIN=$(login admin "$ADMIN_PASSWORD"); [[ "$ADMIN" != null && -n "$ADMIN" ]] || { echo "admin login failed"; exit 1; }
call $ADMIN POST /master/campuses "{\"code\":\"GC$RUN\",\"name\":\"Support Campus\"}"; CAMPUS=$(id)
call $ADMIN POST /master/schools "{\"code\":\"GS$RUN\",\"name\":\"School of Law\",\"campus\":{\"id\":$CAMPUS}}"; SCHOOL=$(id)
call $ADMIN POST /master/departments "{\"code\":\"GD$RUN\",\"name\":\"Law\",\"school\":{\"id\":$SCHOOL}}"; DEPT=$(id)
call $ADMIN POST /master/departments "{\"code\":\"GE$RUN\",\"name\":\"Economics\",\"school\":{\"id\":$SCHOOL}}"; DEPT2=$(id)
call $ADMIN POST /master/programs "{\"code\":\"LL$RUN\",\"name\":\"LL.B\",\"level\":\"UG\",\"durationYears\":3,\"department\":{\"id\":$DEPT}}"; PROG=$(id)
call $ADMIN POST /master/regulations "{\"code\":\"G26$RUN\",\"name\":\"Regulation 2026\",\"program\":{\"id\":$PROG},\"effectiveFrom\":\"2026-06-01\"}"
call $ADMIN POST /master/academic-years "{\"code\":\"GY$RUN\",\"startDate\":\"2026-07-01\",\"endDate\":\"2027-06-30\",\"current\":false}"; AY=$(id)
[[ "$PROG" =~ ^[0-9]+$ && "$AY" =~ ^[0-9]+$ ]] || { echo "setup failed: $BODY"; exit 1; }
mkuser() { call $ADMIN POST /admin/users "{\"username\":\"$1\",\"password\":\"Gv@123456\",\"fullName\":\"$2\",\"userType\":\"$3\",\"uniqueId\":\"GU$RUN-$1\",\"departmentId\":$5,\"roles\":[\"$4\"],\"mustChangePassword\":false}"; id; }
mkuser hgd$RUN "Dr Law HOD" FACULTY HOD $DEPT >/dev/null; mkuser hge$RUN "Dr Econ HOD" FACULTY HOD $DEPT2 >/dev/null
mkuser fng$RUN "Finance Officer" STAFF FINANCE $DEPT >/dev/null; mkuser coe$RUN "Controller of Exams" STAFF COE $DEPT >/dev/null
G1U=$(mkuser gc1$RUN "Cell Member One" STAFF GRIEVANCE $DEPT); mkuser gc2$RUN "Cell Member Two" STAFF GRIEVANCE $DEPT >/dev/null
mkuser aud$RUN "Auditor" STAFF AUDITOR $DEPT >/dev/null; mkuser cns$RUN "Ms Counsellor" STAFF COUNSELLOR $DEPT >/dev/null; mkuser cn2$RUN "Mr Counsellor" STAFF COUNSELLOR $DEPT >/dev/null
HOD=$(login hgd$RUN Gv@123456); HOD2=$(login hge$RUN Gv@123456); FIN=$(login fng$RUN Gv@123456); COE=$(login coe$RUN Gv@123456)
GC1=$(login gc1$RUN Gv@123456); GC2=$(login gc2$RUN Gv@123456); AUD=$(login aud$RUN Gv@123456); CNS=$(login cns$RUN Gv@123456); CN2=$(login cn2$RUN Gv@123456)
SIDS=(); STOK=()
for n in 1 2; do
  call $ADMIN POST /admissions/applications "{\"fullName\":\"Law Student $n\",\"email\":\"g$n.$RUN@applicant.example\",\"programId\":$PROG,\"academicYearId\":$AY}"
  call $ADMIN POST /admissions/applications/$(id)/admit '{"reason":"Support setup"}'
  SIDS+=($(jq -r .student.studentId <<<"$BODY")); u=$(jq -r .student.username <<<"$BODY"); p=$(jq -r .student.temporaryPassword <<<"$BODY")
  t=$(login "$u" "$p"); STOK+=($(curl -s -X POST "$API/auth/change-password" -H "Authorization: Bearer $t" -H 'Content-Type: application/json' -d "{\"currentPassword\":\"$p\",\"newPassword\":\"Grv$n@Stud2x\"}" | jq -r .accessToken))
done
ST1=${STOK[0]}; ST2=${STOK[1]}
call $FIN POST /finance/structure "{\"programId\":$PROG,\"academicYearId\":$AY,\"semester\":1,\"component\":\"TUITION\",\"amount\":60000}"
call $FIN POST /finance/invoices/generate "{\"programId\":$PROG,\"academicYearId\":$AY,\"semester\":1}"
call $FIN GET "/finance/invoices?programId=$PROG&academicYearId=$AY"
INV1=$(jq -r ".[]|select(.studentId==${SIDS[0]})|.id" <<<"$BODY"); INV2=$(jq -r ".[]|select(.studentId==${SIDS[1]})|.id" <<<"$BODY")
[[ "$INV1" =~ ^[0-9]+$ ]] || { echo "invoice setup failed: $BODY"; exit 1; }

echo "== M15 Raising and routing"
raise() { call $1 POST /support/grievances "{\"category\":\"$2\",\"subject\":\"$3\",\"details\":\"Synthetic details for $3\"${4:+,\"invoiceId\":$4}}"; }
raise $ST1 ACADEMIC "Internal marks not shown"; GA=$(id)
check "an academic grievance goes to the HOD, due in 15 days" "$CODE $(jq -r '.handlerRole+" "+(.daysAllowed|tostring)+" "+(.grievanceNo|test("^GRV-")|tostring)' <<<"$BODY")" "200 HOD 15 true"
raise $ST1 FEES "Charged twice" $INV1; GF=$(id); check "a fee grievance cites the student's own invoice" "$CODE $(jq -r .handlerRole <<<"$BODY")" "200 FINANCE"
raise $ST1 FEES "Someone else's" $INV2; check "a student cannot cite another student's invoice" "$CODE" "409"
raise $ST1 ACADEMIC "Wrong place" $INV1; check "only a fee grievance can cite an invoice" "$CODE" "409"
raise $ST2 HARASSMENT "Confidential complaint"; GH=$(id); check "a harassment complaint goes to the cell, confidential" "$(jq -r '.handlerRole+" "+(.confidential|tostring)' <<<"$BODY")" "GRIEVANCE true"
raise $ST2 EXAMINATION "Revaluation delayed"; GE=$(id); check "an examination grievance goes to the COE" "$(jq -r .handlerRole <<<"$BODY")" "COE"
call $HOD POST /support/grievances "{\"category\":\"OTHER\",\"subject\":\"x\",\"details\":\"y\"}"; check "staff cannot raise student grievances" "$CODE" "403"

echo "== M15 Who can see what"
call $HOD GET /support/grievances; check "the law HOD sees the academic grievance" "$(has $GA)" "1"
check "but not the fee grievance" "$(has $GF)" "0"
call $HOD2 GET /support/grievances; check "another department's HOD does not see it" "$(has $GA)" "0"
call $HOD2 POST /support/grievances/$GA/take; check "nor can they take it" "$CODE" "403"
call $FIN GET /support/grievances; check "finance sees the fee grievance" "$(has $GF)" "1"
call $ADMIN GET /support/grievances; check "admin does not see the harassment complaint" "$(has $GH)" "0"
call $ADMIN GET /support/grievances/$GH; check "admin cannot open it directly" "$CODE" "403"
call $AUD GET /support/grievances/$GH; check "nor can the auditor" "$CODE" "403"
call $GC1 GET /support/grievances; check "the grievance cell sees it" "$(has $GH)" "1"
call $ST1 GET /support/grievances/$GH; check "another student cannot open it" "$CODE" "403"
call $ST2 GET /support/grievances/mine; check "the student sees their own grievances" "$(jq 'length' <<<"$BODY")" "2"
call $ADMIN POST /support/grievances/$GA/take; check "admin oversight is read-only" "$CODE" "403"

echo "== M15 Resolve, accept, appeal, final decision"
call $HOD POST /support/grievances/$GA/resolve '{"text":"x"}'; check "a grievance must be taken before it is resolved" "$CODE" "409"
call $HOD POST /support/grievances/$GA/take; check "the HOD takes it" "$(jq -r '.status+" "+.handledByName' <<<"$BODY")" "IN_REVIEW Dr Law HOD"
call $HOD POST /support/grievances/$GA/resolve '{"text":"Marks uploaded to the portal"}'; check "the HOD resolves it" "$(jq -r .status <<<"$BODY")" "RESOLVED"
call $ST1 POST /support/grievances/$GA/accept; check "the student accepts; closed" "$(jq -r .status <<<"$BODY")" "CLOSED"
call $ST1 POST /support/grievances/$GA/appeal '{"text":"late"}'; check "a closed grievance cannot be appealed" "$CODE" "409"
call $FIN POST /support/grievances/$GF/take; call $FIN POST /support/grievances/$GF/resolve '{"text":"Only one payment found; no refund due"}'
call $ST2 POST /support/grievances/$GF/appeal '{"text":"x"}'; check "only the student can appeal their grievance" "$CODE" "403"
call $ST1 POST /support/grievances/$GF/appeal '{"text":"Bank statement shows two debits"}'; check "the student appeals to the cell" "$(jq -r .status <<<"$BODY")" "ESCALATED"
call $FIN POST /support/grievances/$GF/decide '{"text":"x"}'; check "only the grievance cell decides appeals" "$CODE" "403"
call $GC1 POST /support/grievances/$GF/decide '{"text":"Refund the duplicate debit within 7 days"}'
check "the cell gives the final decision" "$(jq -r '.status+" / "+.finalDecision' <<<"$BODY")" "DECIDED / Refund the duplicate debit within 7 days"
check "history: submitted, review, resolved, escalated, decided" "$(jq -r '.history|map(.event)|join(",")' <<<"$BODY")" "SUBMITTED,IN_REVIEW,RESOLVED,ESCALATED,DECIDED"
call $GC1 POST /support/grievances/$GH/take; call $GC1 POST /support/grievances/$GH/resolve '{"text":"Inquiry held; action taken"}'
call $ST2 POST /support/grievances/$GH/appeal '{"text":"Action insufficient"}'
call $GC1 POST /support/grievances/$GH/decide '{"text":"x"}'; check "the member who handled it cannot decide the appeal" "$CODE" "409"
call $GC2 POST /support/grievances/$GH/decide '{"text":"Further action ordered"}'; check "another cell member decides it" "$(jq -r .status <<<"$BODY")" "DECIDED"
call $ST2 POST /support/grievances/$GE/withdraw '{"text":"Revaluation result received"}'; check "the student withdraws an open grievance" "$(jq -r .status <<<"$BODY")" "WITHDRAWN"
call $COE POST /support/grievances/$GE/take; check "a withdrawn grievance cannot be taken" "$CODE" "409"

echo "== M15 Counselling"
slot() { call $1 POST /support/counselling/slots "{\"startsAt\":\"$2\",\"minutes\":$3,\"mode\":\"IN_PERSON\"}"; }
slot $CNS 2027-02-01T10:00 45; SL1=$(id); check "a counsellor publishes a slot" "$CODE" "200"
slot $CNS 2027-02-01T10:30 30; check "a counsellor's slots cannot overlap" "$CODE" "409"
slot $CNS 2027-02-01T11:00 45; SL2=$(id)
slot $CNS 2026-01-01T10:00 30; check "a slot must be in the future" "$CODE" "409"
slot $ST1 2027-02-02T10:00 30; check "students cannot publish slots" "$CODE" "403"
call $ST1 GET /support/counselling/slots; check "students see open slots" "$(has $SL1)" "1"
call $ST1 POST /support/counselling/appointments "{\"slotId\":$SL1,\"concern\":\"Exam stress\"}"; AP1=$(id); check "a student books a slot" "$CODE $(jq -r .status <<<"$BODY")" "200 BOOKED"
call $ST2 POST /support/counselling/appointments "{\"slotId\":$SL1}"; check "a booked slot cannot be booked again" "$CODE" "409"
call $ST1 POST /support/counselling/appointments "{\"slotId\":$SL2}"; check "one appointment per student per day" "$CODE" "409"
call $ST2 GET /support/counselling/slots; check "the booked slot is no longer open" "$(has $SL1)" "0"
call $ST2 POST /support/counselling/appointments/$AP1/cancel; check "another student cannot cancel it" "$CODE" "403"
call $CN2 POST /support/counselling/appointments/$AP1/complete '{"outcome":"COMPLETED","note":"x"}'; check "another counsellor cannot close the session" "$CODE" "403"
call $CNS POST /support/counselling/appointments/$AP1/complete '{"outcome":"COMPLETED","note":"Synthetic note: discussed study plan"}'
check "the counsellor closes the session with a private note" "$(jq -r '.status+" "+(.hasNote|tostring)' <<<"$BODY")" "COMPLETED true"
call $CNS GET /support/counselling/appointments/$AP1/note; check "the counsellor reads their note" "$CODE $(jq -r '.note|test("study plan")' <<<"$BODY")" "200 true"
call $CN2 GET /support/counselling/appointments/$AP1/note; check "another counsellor cannot read it" "$CODE" "403"
call $ADMIN GET /support/counselling/appointments/$AP1/note; check "admin cannot read it" "$CODE" "403"
call $ST1 GET /support/counselling/appointments/mine; check "the student's list carries no note text" "$(jq -r 'map(has("note"))|any|tostring' <<<"$BODY")" "false"
call $ST2 POST /support/counselling/appointments "{\"slotId\":$SL2}"; AP2=$(id)
call $ST2 POST /support/counselling/appointments/$AP2/cancel; check "the student cancels; the slot is open again" "$(jq -r .status <<<"$BODY") $(curl -s -H "Authorization: Bearer $ST1" $API/support/counselling/slots | jq "map(select(.id==$SL2))|length")" "CANCELLED 1"

echo
echo "Result: $PASS passed, $FAIL failed"
[[ $FAIL -eq 0 ]]
