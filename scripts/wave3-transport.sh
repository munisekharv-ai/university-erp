#!/usr/bin/env bash
# Phase 2 wave 3 (M20): verify routes, seat limits and transport passes linked to an M10 fee invoice.
# Synthetic data only.   API=http://localhost:8080/api ./scripts/wave3-transport.sh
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
call $ADMIN POST /master/campuses "{\"code\":\"TC$RUN\",\"name\":\"Transport Campus\"}"; CAMPUS=$(id)
call $ADMIN POST /master/schools "{\"code\":\"TS$RUN\",\"name\":\"School of Design\",\"campus\":{\"id\":$CAMPUS}}"; SCHOOL=$(id)
call $ADMIN POST /master/departments "{\"code\":\"TD$RUN\",\"name\":\"Design\",\"school\":{\"id\":$SCHOOL}}"; DEPT=$(id)
call $ADMIN POST /master/programs "{\"code\":\"BD$RUN\",\"name\":\"B.Des\",\"level\":\"UG\",\"durationYears\":4,\"department\":{\"id\":$DEPT}}"; PROG=$(id)
call $ADMIN POST /master/regulations "{\"code\":\"T26$RUN\",\"name\":\"Regulation 2026\",\"program\":{\"id\":$PROG},\"effectiveFrom\":\"2026-06-01\"}"
call $ADMIN POST /master/academic-years "{\"code\":\"TY$RUN\",\"startDate\":\"2026-07-01\",\"endDate\":\"2027-06-30\",\"current\":false}"; AY=$(id)
[[ "$PROG" =~ ^[0-9]+$ && "$AY" =~ ^[0-9]+$ ]] || { echo "setup failed: $BODY"; exit 1; }
mkuser() { call $ADMIN POST /admin/users "{\"username\":\"$1\",\"password\":\"Tr@123456\",\"fullName\":\"$2\",\"userType\":\"STAFF\",\"uniqueId\":\"TU$RUN-$1\",\"departmentId\":$DEPT,\"roles\":[\"$3\"],\"mustChangePassword\":false}"; }
mkuser trn$RUN "Transport Officer" TRANSPORT; mkuser ftn$RUN "Finance Officer" FINANCE
TRN=$(login trn$RUN Tr@123456); FIN=$(login ftn$RUN Tr@123456)
SIDS=(); STOK=()
for n in 1 2 3; do
  call $ADMIN POST /admissions/applications "{\"fullName\":\"Design Student $n\",\"email\":\"t$n.$RUN@applicant.example\",\"programId\":$PROG,\"academicYearId\":$AY}"
  call $ADMIN POST /admissions/applications/$(id)/admit '{"reason":"Transport setup"}'
  SIDS+=($(jq -r .student.studentId <<<"$BODY")); u=$(jq -r .student.username <<<"$BODY"); p=$(jq -r .student.temporaryPassword <<<"$BODY")
  t=$(login "$u" "$p"); STOK+=($(curl -s -X POST "$API/auth/change-password" -H "Authorization: Bearer $t" -H 'Content-Type: application/json' -d "{\"currentPassword\":\"$p\",\"newPassword\":\"Bus$n@Stud2x\"}" | jq -r .accessToken))
done
ST1=${STOK[0]}; ST2=${STOK[1]}; ST3=${STOK[2]}
# the semester's tuition invoices exist already; a transport invoice must sit beside them
call $FIN POST /finance/structure "{\"programId\":$PROG,\"academicYearId\":$AY,\"semester\":1,\"component\":\"TUITION\",\"amount\":70000}"
call $FIN POST /finance/invoices/generate "{\"programId\":$PROG,\"academicYearId\":$AY,\"semester\":1}"
check "setup: tuition invoices issued" "$(jq -r .issued <<<"$BODY")" "3"

echo "== M20 Vehicles, routes and stops"
call $TRN POST /transport/vehicles "{\"regNo\":\"KA01 T$RUN\",\"seats\":2,\"driver\":\"Synthetic Driver\"}"; VEH=$(id); check "the officer registers a 2-seat vehicle" "$CODE" "200"
call $TRN POST /transport/vehicles "{\"regNo\":\"ka01t$RUN\",\"seats\":40}"; check "registration numbers are unique" "$CODE" "409"
call $ST1 POST /transport/vehicles "{\"regNo\":\"X$RUN\",\"seats\":4}"; check "students cannot register vehicles" "$CODE" "403"
call $TRN POST /transport/routes "{\"code\":\"R$RUN\",\"name\":\"City Centre loop\",\"feePerSemester\":6500}"; RT=$(id); check "the officer adds a route" "$CODE" "200"
stop() { call $TRN POST /transport/routes/$RT/stops "{\"seq\":$1,\"name\":\"$2\",\"pickupTime\":\"$3\"}"; }
stop 1 "Railway Station" 07:15; stop 2 "Market Square" 07:30; stop 3 "Hospital Junction" 07:45
check "three stops in order" "$(jq -r '.stops|map(.name)|join(",")' <<<"$BODY")" "Railway Station,Market Square,Hospital Junction"
STOP2=$(jq -r '.stops[1].id' <<<"$BODY")
stop 4 "Lake Gate" 07:20; check "pickup times must get later along the route" "$CODE" "409"
stop 2 "Duplicate" 08:00; check "stop numbers are unique on a route" "$CODE" "409"
call $TRN POST /transport/routes "{\"code\":\"Q$RUN\",\"name\":\"Other route\",\"feePerSemester\":5000}"; RT2=$(id)
call $TRN POST /transport/routes/$RT2/stops '{"seq":1,"name":"Bus Stand","pickupTime":"07:00"}'; OTHERSTOP=$(jq -r '.stops[0].id' <<<"$BODY")

echo "== M20 Applying for a pass"
apply() { call $1 POST /transport/passes "{\"routeId\":$RT,\"stopId\":$2,\"academicYearId\":$AY,\"semester\":1}"; }
apply $ST1 $OTHERSTOP; check "the stop must be on the chosen route" "$CODE" "409"
apply $ST1 $STOP2; P1=$(id); check "a student applies for a pass" "$CODE $(jq -r '.status+" "+(.passNo|test("^TP-")|tostring)+" "+.pickupTime' <<<"$BODY")" "200 APPLIED true 07:30"
apply $ST1 $STOP2; check "one pass per student per semester" "$CODE" "409"
call $TRN POST /transport/passes "{\"routeId\":$RT,\"stopId\":$STOP2,\"academicYearId\":$AY,\"semester\":1}"; check "staff cannot apply for student passes" "$CODE" "403"
call $ST2 GET /transport/passes/$P1; check "another student cannot see the pass" "$CODE" "403"
call $TRN POST /transport/passes/$P1/approve; check "a route without a vehicle cannot approve passes" "$CODE $(jq -r '.detail|test("no vehicle")' <<<"$BODY")" "409 true"
call $TRN POST /transport/routes/$RT/vehicle "{\"vehicleId\":$VEH}"; check "the vehicle is assigned to the route" "$(jq -r .seats <<<"$BODY")" "2"
call $TRN POST /transport/routes/$RT2/vehicle "{\"vehicleId\":$VEH}"; check "a vehicle runs only one route" "$CODE" "409"

echo "== M20 Approval raises an M10 transport invoice"
call $ST1 POST /transport/passes/$P1/approve; check "students cannot approve" "$CODE" "403"
call $TRN POST /transport/passes/$P1/approve
check "approved, waiting for payment" "$CODE $(jq -r '.status+" "+(.fee|tostring)' <<<"$BODY")" "200 AWAITING_PAYMENT 6500.00"
INV=$(jq -r .invoiceId <<<"$BODY"); INVNO=$(jq -r .invoiceNo <<<"$BODY")
call $FIN GET /finance/invoices/$INV
check "M10 holds a TRANSPORT invoice for the route fee" "$(jq -r '.purpose+" "+(.total|tostring)+" "+.status+" "+.lines[0].component' <<<"$BODY")" "TRANSPORT 6500.00 UNPAID TRANSPORT_R$RUN"
check "the invoice belongs to the student" "$(jq -r .studentId <<<"$BODY")" "${SIDS[0]}"
call $ST1 GET /finance/invoices/me; check "the student sees tuition and transport invoices" "$(jq -r 'map(.purpose)|sort|join(",")' <<<"$BODY")" "TRANSPORT,TUITION"
call $FIN POST /finance/invoices/generate "{\"programId\":$PROG,\"academicYearId\":$AY,\"semester\":1}"; check "tuition generation still sees every student as invoiced" "$(jq -r '"\(.issued)/\(.alreadyInvoiced)"' <<<"$BODY")" "0/3"
call $TRN GET /transport/passes/check/$(curl -s -H "Authorization: Bearer $ST1" $API/transport/passes/mine | jq -r '.[0].passNo')
check "on board, an unpaid pass is not valid" "$(jq -r '"\(.valid) \(.status)"' <<<"$BODY")" "false AWAITING_PAYMENT"

echo "== M20 Payment activates the pass (wave 3 demonstration)"
call $FIN POST /finance/invoices/$INV/payments "{\"amount\":3000,\"mode\":\"UPI\",\"reference\":\"TUPI$RUN-1\"}"
call $ST1 GET /transport/passes/$P1; check "a part payment keeps the pass waiting" "$(jq -r .status <<<"$BODY")" "AWAITING_PAYMENT"
call $FIN POST /finance/invoices/$INV/payments "{\"amount\":3500,\"mode\":\"UPI\",\"reference\":\"TUPI$RUN-2\"}"; check "the invoice is now paid" "$(jq -r .status <<<"$BODY")" "PAID"
call $ST1 GET /transport/passes/$P1; check "the pass is active once its fee record is paid" "$(jq -r '.status+" "+.invoiceNo' <<<"$BODY")" "ACTIVE $INVNO"
PNO=$(jq -r .passNo <<<"$BODY")
call $TRN GET /transport/passes/check/$PNO; check "on board, the paid pass is valid" "$(jq -r '"\(.valid) \(.stop)"' <<<"$BODY")" "true Market Square"

echo "== M20 Seat limit, rejection and cancellation"
apply $ST2 $STOP2; P2=$(id); call $TRN POST /transport/passes/$P2/approve; check "second pass approved (seat 2 of 2)" "$(jq -r .status <<<"$BODY")" "AWAITING_PAYMENT"
apply $ST3 $STOP2; P3=$(id); call $TRN POST /transport/passes/$P3/approve; check "a full route refuses another pass" "$CODE $(jq -r '.detail|test("full")' <<<"$BODY")" "409 true"
call $ST2 POST /transport/passes/$P2/cancel '{"reason":"Moved into the hostel"}'; check "a student cancels their own pass" "$(jq -r .status <<<"$BODY")" "CANCELLED"
call $TRN POST /transport/passes/$P3/approve; check "the freed seat goes to the next applicant" "$(jq -r .status <<<"$BODY")" "AWAITING_PAYMENT"
call $ST3 POST /transport/passes/$P3/cancel '{"reason":"x"}'; call $ST3 POST /transport/passes "{\"routeId\":$RT2,\"stopId\":$OTHERSTOP,\"academicYearId\":$AY,\"semester\":1}"; P4=$(id)
call $TRN POST /transport/passes/$P4/reject '{"reason":"Route Q has no vehicle this semester"}'; check "the officer rejects with a reason" "$(jq -r .status <<<"$BODY")" "REJECTED"
call $TRN POST /transport/passes/$P4/approve; check "a rejected application cannot be approved" "$CODE" "409"
call $ST1 POST /transport/passes/$P2/cancel '{"reason":"x"}'; check "a student cannot cancel someone else's pass" "$CODE" "403"
call $TRN GET "/transport/passes?routeId=$RT&status=ACTIVE"; check "the officer lists active passes on the route" "$(jq length <<<"$BODY")" "1"

echo
echo "Result: $PASS passed, $FAIL failed"
[[ $FAIL -eq 0 ]]
