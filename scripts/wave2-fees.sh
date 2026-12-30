#!/usr/bin/env bash
# Phase 2 wave 2 (M10): verify fee records. Synthetic data only.
#   API=http://localhost:8080/api ./scripts/wave2-fees.sh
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

echo "== Setup: program with 3 admitted students (run $RUN)"
ADMIN=$(login admin "$ADMIN_PASSWORD"); [[ "$ADMIN" != null && -n "$ADMIN" ]] || { echo "admin login failed"; exit 1; }
call $ADMIN POST /master/campuses "{\"code\":\"FC$RUN\",\"name\":\"Fees Campus\"}"; CAMPUS=$(id)
call $ADMIN POST /master/schools "{\"code\":\"FS$RUN\",\"name\":\"School of Commerce\",\"campus\":{\"id\":$CAMPUS}}"; SCHOOL=$(id)
call $ADMIN POST /master/departments "{\"code\":\"FD$RUN\",\"name\":\"Commerce\",\"school\":{\"id\":$SCHOOL}}"; DEPT=$(id)
call $ADMIN POST /master/programs "{\"code\":\"BC$RUN\",\"name\":\"B.Com\",\"level\":\"UG\",\"durationYears\":3,\"department\":{\"id\":$DEPT}}"; PROG=$(id)
call $ADMIN POST /master/regulations "{\"code\":\"F26$RUN\",\"name\":\"Regulation 2026\",\"program\":{\"id\":$PROG},\"effectiveFrom\":\"2026-06-01\"}"
call $ADMIN POST /master/academic-years "{\"code\":\"FY$RUN\",\"startDate\":\"2026-07-01\",\"endDate\":\"2027-06-30\",\"current\":false}"; AY=$(id)
[[ "$PROG" =~ ^[0-9]+$ && "$AY" =~ ^[0-9]+$ ]] || { echo "setup failed: $BODY"; exit 1; }
call $ADMIN POST /admin/users "{\"username\":\"fin$RUN\",\"password\":\"Fees@12345\",\"fullName\":\"Finance Officer\",\"userType\":\"STAFF\",\"uniqueId\":\"FE$RUN\",\"departmentId\":$DEPT,\"roles\":[\"FINANCE\"],\"mustChangePassword\":false}"
FIN=$(login fin$RUN Fees@12345)
SIDS=(); STOK=()
for n in 1 2 3; do
  call $ADMIN POST /admissions/applications "{\"fullName\":\"Fee Student $n\",\"email\":\"f$n.$RUN@applicant.example\",\"programId\":$PROG,\"academicYearId\":$AY}"
  call $ADMIN POST /admissions/applications/$(id)/admit '{"reason":"Fees setup"}'
  SIDS+=($(jq -r .student.studentId <<<"$BODY")); u=$(jq -r .student.username <<<"$BODY"); p=$(jq -r .student.temporaryPassword <<<"$BODY")
  t=$(login "$u" "$p"); STOK+=($(curl -s -X POST "$API/auth/change-password" -H "Authorization: Bearer $t" -H 'Content-Type: application/json' -d "{\"currentPassword\":\"$p\",\"newPassword\":\"Fees$n@Stud2x\"}" | jq -r .accessToken))
done
S1=${SIDS[0]}

echo "== M10 Fee structure and invoices"
gen() { call $FIN POST /finance/invoices/generate "{\"programId\":$PROG,\"academicYearId\":$AY,\"semester\":1}"; }
gen; check "invoices need a fee structure first" "$CODE" "409"
item() { call $FIN POST /finance/structure "{\"programId\":$PROG,\"academicYearId\":$AY,\"semester\":1,\"component\":\"$1\",\"amount\":$2}"; }
item TUITION 45000; item "Exam fee" 2500; item LIBRARY 1500
check "fee structure has 3 components" "$(jq -r 'map(.component)|join(",")' <<<"$BODY")" "EXAM_FEE,LIBRARY,TUITION"
item TUITION 1; check "a component cannot be set twice" "$CODE" "409"
gen; check "one invoice per student, total 49000" "$(jq -r '[.issued, .invoiceTotal]|join("/")' <<<"$BODY")" "3/49000.00"
gen; check "generating again issues nothing new" "$(jq -r '[.issued,.alreadyInvoiced]|join("/")' <<<"$BODY")" "0/3"
call $FIN GET "/finance/invoices?programId=$PROG&academicYearId=$AY"
INV1=$(jq -r ".[]|select(.studentId==$S1)|.id" <<<"$BODY"); INV2=$(jq -r ".[]|select(.studentId==${SIDS[1]})|.id" <<<"$BODY"); INV3=$(jq -r ".[]|select(.studentId==${SIDS[2]})|.id" <<<"$BODY")
check "all 3 invoices start UNPAID" "$(jq -r 'map(.status)|unique|join(",")' <<<"$BODY")" "UNPAID"
item SPORTS 800
call $FIN GET /finance/invoices/$INV1; check "a later structure change does not alter an issued invoice" "$(jq -r '[.total, (.lines|length)]|join("/")' <<<"$BODY")" "49000.00/3"

echo "== M10 Payments and concessions"
pay() { call $FIN POST /finance/invoices/$1/payments "{\"amount\":$2,\"mode\":\"$3\",\"reference\":\"$4\"}"; }
pay $INV1 20000 UPI "UPI$RUN-1"; check "part payment gives PARTIAL with balance 29000 and a receipt" "$(jq -r '[.status,.balance,(.receiptNo|test("^RCT-"))]|join(" ")' <<<"$BODY")" "PARTIAL 29000.00 true"
pay $INV1 5000 CARD "UPI$RUN-1"; check "a payment reference cannot be used twice" "$CODE" "409"
pay $INV1 30000 CASH "CASH$RUN-1"; check "overpayment is refused" "$CODE $(jq -r '.detail|test("more than the balance")' <<<"$BODY")" "409 true"
pay $INV1 29000 BANK_TRANSFER "NEFT$RUN-1"; check "paying the balance marks the invoice PAID" "$(jq -r '[.status,.balance,(.payments|length)]|join(" ")' <<<"$BODY")" "PAID 0.00 2"
call $FIN POST /finance/invoices/$INV2/concessions '{"amount":9000,"reason":"Merit scholarship 2026"}'
check "a scholarship concession reduces the balance" "$(jq -r '[.status,.balance]|join(" ")' <<<"$BODY")" "UNPAID 40000.00"
call $FIN POST /finance/invoices/$INV2/concessions '{"amount":50000,"reason":"too much"}'; check "a concession above the balance is refused" "$CODE" "409"
pay $INV2 40000 DD "DD$RUN-1"; check "concession plus payment settles the invoice" "$(jq -r .status <<<"$BODY")" "PAID"
pay $INV3 0 CASH "ZERO$RUN"; check "a zero payment is refused" "$CODE" "400"
call ${STOK[0]} POST /finance/invoices/$INV3/payments "{\"amount\":10,\"mode\":\"CASH\",\"reference\":\"S$RUN\"}"; check "students cannot record payments" "$CODE" "403"

echo "== Student view"
call ${STOK[0]} GET /finance/invoices/me; check "student sees only their own invoice, PAID" "$(jq -r '[length, .[0].status]|join(" ")' <<<"$BODY")" "1 PAID"
call ${STOK[0]} GET /finance/invoices/$INV3; check "student cannot open another student's invoice" "$CODE" "403"
call ${STOK[0]} GET /finance/invoices/$INV1; check "student can open their own invoice with both receipts" "$CODE $(jq '.payments|length' <<<"$BODY")" "200 2"
call $FIN GET "/finance/invoices?programId=$PROG&status=UNPAID"; check "1 invoice still UNPAID" "$(jq length <<<"$BODY")" "1"

echo "== Audit"
call $ADMIN GET "/audit?entityType=FEE_INVOICE&size=200"
n=$(jq '(.content // .)|length' <<<"$BODY"); [[ $n -gt 0 ]] && ok "audit rows for FEE_INVOICE ($n)" || bad "no audit rows for FEE_INVOICE"
echo
echo "Result: $PASS passed, $FAIL failed"
[[ $FAIL -eq 0 ]]
