#!/usr/bin/env bash
# Phase 2 wave 3 (M13): verify the library catalogue, loans, holds and fines. Synthetic data only.
#   API=http://localhost:8080/api ./scripts/wave3-library.sh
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
call $ADMIN POST /master/campuses "{\"code\":\"LC$RUN\",\"name\":\"Library Campus\"}"; CAMPUS=$(id)
call $ADMIN POST /master/schools "{\"code\":\"LS$RUN\",\"name\":\"School of Letters\",\"campus\":{\"id\":$CAMPUS}}"; SCHOOL=$(id)
call $ADMIN POST /master/departments "{\"code\":\"LD$RUN\",\"name\":\"English\",\"school\":{\"id\":$SCHOOL}}"; DEPT=$(id)
[[ "$DEPT" =~ ^[0-9]+$ ]] || { echo "setup failed: $BODY"; exit 1; }
mkuser() { call $ADMIN POST /admin/users "{\"username\":\"$1\",\"password\":\"Lb@123456\",\"fullName\":\"$2\",\"userType\":\"$3\",\"uniqueId\":\"LU$RUN-$1\",\"departmentId\":$DEPT,\"roles\":[\"$4\"],\"mustChangePassword\":false}"; id; }
LU=$(mkuser lib$RUN "Head Librarian" STAFF LIBRARIAN)
S1=$(mkuser s1l$RUN "Asha Student" STUDENT STUDENT); S2=$(mkuser s2l$RUN "Bala Student" STUDENT STUDENT); S3=$(mkuser s3l$RUN "Chitra Student" STUDENT STUDENT)
F1=$(mkuser f1l$RUN "Dr Devi Faculty" FACULTY FACULTY)
LIB=$(login lib$RUN Lb@123456); ST1=$(login s1l$RUN Lb@123456); ST2=$(login s2l$RUN Lb@123456); ST3=$(login s3l$RUN Lb@123456); FA1=$(login f1l$RUN Lb@123456)

echo "== M13 Catalogue"
title() { call $LIB POST /library/titles "{\"isbn\":\"$1\",\"title\":\"$2\",\"authors\":\"$3\",\"publisher\":\"Synthetic Press\",\"year\":2020}"; }
title "978$RUN""001" "Synthetic Poetry $RUN" "A. Writer"; T1=$(id); check "librarian catalogues a title" "$CODE" "200"
title "978$RUN""001" "Duplicate" "X"; check "ISBNs are unique" "$CODE" "409"
call $ST1 POST /library/titles "{\"isbn\":\"979$RUN\",\"title\":\"x\",\"authors\":\"y\"}"; check "students cannot catalogue" "$CODE" "403"
call $LIB POST /library/titles/$T1/copies "{\"accessionNo\":\"AC$RUN-1\",\"shelf\":\"P-12\"}"; C1=$(jq -r '.copies[0].id' <<<"$BODY")
call $LIB POST /library/titles/$T1/copies "{\"accessionNo\":\"ac$RUN-1\"}"; check "accession numbers are unique" "$CODE" "409"
title "978$RUN""002" "Synthetic Prose $RUN" "B. Author"; T2=$(id)
for n in 1 2 3 4 5; do call $LIB POST /library/titles/$T2/copies "{\"accessionNo\":\"BC$RUN-$n\"}"; done
check "five copies of the second title" "$(jq -r .available <<<"$BODY")" "5"
call $ST1 GET "/library/titles?q=poetry%20$RUN"; check "anyone can search the catalogue" "$CODE $(jq length <<<"$BODY")" "200 1"
call $ST1 GET /library/policy; check "students borrow 4 books for 14 days" "$(jq -r 'map(select(.borrowerType=="STUDENT"))[0]|"\(.maxLoans) \(.loanDays)"' <<<"$BODY")" "4 14"

echo "== M13 Loans and limits"
issue() { call $LIB POST /library/loans "{\"accessionNo\":\"$1\",\"userId\":$2,\"issuedOn\":\"$3\"}"; }
issue "AC$RUN-1" $S1 2026-12-01; L1=$(id)
check "a student borrows a copy, due in 14 days" "$CODE $(jq -r '.dueOn+" "+.copyStatus' <<<"$BODY")" "200 2026-12-15 ON_LOAN"
issue "AC$RUN-1" $S2 2026-12-01; check "a copy on loan cannot be issued again" "$CODE" "409"
call $ST1 POST /library/loans "{\"accessionNo\":\"BC$RUN-1\",\"userId\":$S1,\"issuedOn\":\"2026-12-01\"}"; check "students cannot issue books themselves" "$CODE" "403"
for n in 1 2 3; do issue "BC$RUN-$n" $S1 2026-12-01; done
issue "BC$RUN-4" $S1 2026-12-01; check "a fifth book exceeds the student limit of 4" "$CODE $(jq -r '.detail|test("limit")' <<<"$BODY")" "409 true"
issue "BC$RUN-4" $F1 2026-12-01; check "faculty borrow for 30 days" "$(jq -r .dueOn <<<"$BODY")" "2026-12-31"
call $ST1 GET /library/loans/me; check "a borrower sees their 4 open loans" "$(jq '[.loans[]|select(.returnedOn==null)]|length' <<<"$BODY")" "4"
BL=$(jq -r "[.loans[]|select(.accessionNo==\"BC$RUN-1\")][0].id" <<<"$BODY")

echo "== M13 Holds"
call $ST2 POST /library/holds "{\"titleId\":$T2}"; check "no hold while a copy is on the shelf" "$CODE" "409"
call $ST2 POST /library/holds "{\"titleId\":$T1}"; H2=$(id); check "student 2 queues for the only copy" "$CODE $(jq -r '.status+" "+(.position|tostring)' <<<"$BODY")" "200 WAITING 1"
call $ST3 POST /library/holds "{\"titleId\":$T1}"; H3=$(id); check "student 3 is second in the queue" "$(jq -r .position <<<"$BODY")" "2"
call $ST2 POST /library/holds "{\"titleId\":$T1}"; check "one hold per person per title" "$CODE" "409"
call $ST1 POST /library/holds "{\"titleId\":$T1}"; check "the current borrower cannot queue for it" "$CODE" "409"
call $ST1 POST /library/loans/$L1/renew '{"renewedOn":"2026-12-10"}'; check "no renewal while others are waiting" "$CODE $(jq -r '.detail|test("waiting")' <<<"$BODY")" "409 true"

echo "== M13 Late return, fine and the hold queue"
call $LIB POST /library/loans/$L1/return '{"returnedOn":"2026-12-20"}'
check "returned 5 days late: fine of 10.00" "$CODE $(jq -r '.fine.amount' <<<"$BODY")" "200 10.00"
check "the returned copy is kept for the queue" "$(jq -r .copyStatus <<<"$BODY")" "ON_HOLD"
call $ST2 GET /library/loans/me; check "student 2's hold is ready" "$(jq -r "[.holds[]|select(.id==$H2)][0].status" <<<"$BODY")" "READY"
issue "AC$RUN-1" $S3 2026-12-21; check "the kept copy cannot go to someone else" "$CODE" "409"
issue "AC$RUN-1" $S1 2026-12-21; check "nor back to the late borrower" "$CODE" "409"
issue "BC$RUN-5" $S1 2026-12-21; check "unpaid fines block new loans" "$CODE $(jq -r '.detail|test("unpaid")' <<<"$BODY")" "409 true"
issue "AC$RUN-1" $S2 2026-12-21; L2=$(id); check "the first in the queue borrows the kept copy" "$CODE" "200"
call $ST3 GET /library/loans/me; check "student 3 is now first in line" "$(jq -r "[.holds[]|select(.id==$H3)][0].position" <<<"$BODY")" "1"
call $ST1 GET /library/loans/me; FINE=$(jq -r '.fines[0].id' <<<"$BODY"); check "the borrower sees the unpaid fine" "$(jq -r .unpaidFines <<<"$BODY")" "10.00"
call $ST1 POST /library/fines/$FINE/pay; check "students cannot mark their fine paid" "$CODE" "403"
call $LIB POST /library/fines/$FINE/pay; check "librarian takes payment with a receipt" "$CODE $(jq -r '.receiptNo|test("^LIB-")' <<<"$BODY")" "200 true"
call $LIB POST /library/fines/$FINE/pay; check "a fine is paid only once" "$CODE" "409"
issue "BC$RUN-5" $S1 2026-12-21; check "after paying, borrowing is allowed again (back under the limit)" "$CODE" "200"

echo "== M13 Renewal"
call $ST2 POST /library/loans/$BL/renew '{"renewedOn":"2026-12-10"}'; check "a student cannot renew someone else's loan" "$CODE" "403"
call $ST1 POST /library/loans/$BL/renew '{"renewedOn":"2026-12-10"}'; check "a borrower renews before the due date" "$CODE $(jq -r '.dueOn+" "+(.renewed|tostring)' <<<"$BODY")" "200 2026-12-24 true"
call $ST1 POST /library/loans/$BL/renew '{"renewedOn":"2026-12-12"}'; check "a loan renews only once" "$CODE" "409"
BL2=$(curl -s -H "Authorization: Bearer $ST1" $API/library/loans/me | jq -r "[.loans[]|select(.accessionNo==\"BC$RUN-2\")][0].id")
call $ST1 POST /library/loans/$BL2/renew '{"renewedOn":"2026-12-16"}'; check "an overdue loan cannot be renewed" "$CODE" "409"

echo "== M13 Lost copy, withdrawal and access"
call $LIB POST /library/loans/$BL2/lost '{"reportedOn":"2026-12-22","replacementCost":450}'
check "a lost copy closes the loan with a replacement fine" "$CODE $(jq -r '(.fine.amount|tostring)+" "+.copyStatus' <<<"$BODY")" "200 450.00 LOST"
call $LIB POST /library/loans/$BL2/return '{"returnedOn":"2026-12-23"}'; check "a closed loan cannot be returned again" "$CODE" "409"
call $LIB GET "/library/fines?userId=$S1&unpaid=true"; check "the unpaid list shows the replacement fine" "$(jq length <<<"$BODY")" "1"
call $LIB POST /library/copies/$C1/withdraw; check "a copy on loan cannot be withdrawn" "$CODE" "409"
call $ST3 POST /library/holds/$H3/cancel; check "a borrower cancels their own hold" "$(jq -r .status <<<"$BODY")" "CANCELLED"
call $ST1 GET /library/loans; check "students cannot list everyone's loans" "$CODE" "403"
call $ADMIN POST /hr/employees "{\"userId\":$F1,\"employeeNo\":\"LE$RUN\",\"departmentId\":$DEPT,\"designation\":\"Lecturer\",\"employmentType\":\"CONTRACT\",\"joinedOn\":\"2024-01-01\"}"
call $ADMIN POST /hr/employees/$F1/exit '{"exitedOn":"2026-12-20","reason":"Contract ended"}'
issue "BC$RUN-5" $F1 2026-12-22; check "an employee who has left cannot borrow (M11 link)" "$CODE $(jq -r '.detail|test("left")' <<<"$BODY")" "409 true"

echo "== M13 Desk lookup (screens)"
call $LIB GET "/library/borrowers?q=chitra%20student"; check "the desk finds a borrower by name" "$(jq -r '.[0].fullName' <<<"$BODY")" "Chitra Student"
call $ST1 GET "/library/borrowers?q=chitra"; check "students cannot look up borrowers" "$CODE" "403"

echo
echo "Result: $PASS passed, $FAIL failed"
[[ $FAIL -eq 0 ]]
