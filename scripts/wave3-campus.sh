#!/usr/bin/env bash
# Phase 2 wave 3 (M14): verify service requests (with an M12 asset) and facility bookings. Synthetic data only.
#   API=http://localhost:8080/api ./scripts/wave3-campus.sh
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
call $ADMIN POST /master/campuses "{\"code\":\"KC$RUN\",\"name\":\"Services Campus\"}"; CAMPUS=$(id)
call $ADMIN POST /master/schools "{\"code\":\"KS$RUN\",\"name\":\"School of Engineering\",\"campus\":{\"id\":$CAMPUS}}"; SCHOOL=$(id)
call $ADMIN POST /master/departments "{\"code\":\"KD$RUN\",\"name\":\"Mechanical\",\"school\":{\"id\":$SCHOOL}}"; DEPT=$(id)
[[ "$DEPT" =~ ^[0-9]+$ ]] || { echo "setup failed: $BODY"; exit 1; }
mkuser() { call $ADMIN POST /admin/users "{\"username\":\"$1\",\"password\":\"Cs@123456\",\"fullName\":\"$2\",\"userType\":\"$3\",\"uniqueId\":\"KU$RUN-$1\",\"departmentId\":$DEPT,\"roles\":[\"$4\"],\"mustChangePassword\":false}"; id; }
OU=$(mkuser cso$RUN "Campus Officer" STAFF CAMPUS); TU=$(mkuser tec$RUN "Ravi Electrician" STAFF CAMPUS); T2U=$(mkuser te2$RUN "Sunil Plumber" STAFF CAMPUS)
SU=$(mkuser stk$RUN "Hostel Student" STUDENT STUDENT); S2U=$(mkuser st2$RUN "Other Student" STUDENT STUDENT)
FU=$(mkuser fck$RUN "Dr Mech Faculty" FACULTY FACULTY); HU=$(mkuser hck$RUN "Dr Mech HOD" FACULTY HOD)
OFF=$(login cso$RUN Cs@123456); TEC=$(login tec$RUN Cs@123456); TE2=$(login te2$RUN Cs@123456); STU=$(login stk$RUN Cs@123456); ST2=$(login st2$RUN Cs@123456)
FAC=$(login fck$RUN Cs@123456); HOD=$(login hck$RUN Cs@123456)
# two projectors received through M12, one of them later disposed
call $ADMIN POST /procurement/vendors "{\"code\":\"KV$RUN\",\"name\":\"Synthetic AV\"}"; VEN=$(id)
call $ADMIN POST /procurement/items "{\"code\":\"KP$RUN\",\"name\":\"Projector\",\"unit\":\"each\",\"kind\":\"ASSET\"}"; ITEM=$(id)
call $FAC POST /procurement/requests "{\"purpose\":\"Classroom projectors\",\"lines\":[{\"itemId\":$ITEM,\"quantity\":2,\"estimatedUnitCost\":30000}]}"; PR=$(id)
call $HOD POST /procurement/requests/$PR/approve '{}'
call $ADMIN POST /procurement/orders "{\"requestId\":$PR,\"vendorId\":$VEN,\"lines\":[{\"itemId\":$ITEM,\"quantity\":2,\"unitPrice\":29500}]}"; PO=$(id)
call $ADMIN POST /procurement/orders/$PO/receipts '{"receivedOn":"2026-12-20","lines":[{"itemId":'$ITEM',"quantity":2}]}'
TAG1=$(jq -r '.assetTags[0]' <<<"$BODY"); TAG2=$(jq -r '.assetTags[1]' <<<"$BODY")
[[ "$TAG1" == AST-* ]] || { echo "asset setup failed: $BODY"; exit 1; }
A2=$(curl -s -H "Authorization: Bearer $ADMIN" "$API/procurement/assets?departmentId=$DEPT" | jq -r "map(select(.tag==\"$TAG2\"))[0].id")
call $ADMIN POST /procurement/assets/$A2/dispose '{"disposedOn":"2026-12-21","reason":"Dropped in transit"}'

echo "== M14 Raising service requests"
raise() { call $1 POST /campus/requests "{\"category\":\"$2\",\"priority\":\"$3\",\"location\":\"$4\",\"description\":\"$5\"${6:+,\"assetTag\":\"$6\"}}"; }
raise $STU HOSTEL HIGH "Hostel B room 214" "Ceiling fan not working"; R1=$(id)
check "a student raises a request" "$CODE $(jq -r '.status+" "+(.requestNo|test("^SR-")|tostring)' <<<"$BODY")" "200 OPEN true"
check "HIGH priority is due in 24 hours" "$(jq -r .slaHours <<<"$BODY")" "24"
raise $FAC IT LOW "Room M-101" "Projector flickers" "$TAG1"; R2=$(id)
check "a request can name an M12 asset" "$CODE $(jq -r '.assetTag+" "+(.slaHours|tostring)' <<<"$BODY")" "200 $TAG1 168"
raise $FAC IT MEDIUM "Room M-102" "Projector missing" "$TAG2"; check "a disposed asset cannot be named" "$CODE" "409"
raise $FAC IT MEDIUM "Room M-102" "Projector" "AST-999999999"; check "an unknown asset tag is refused" "$CODE" "404"
raise $STU URGENT HIGH "x" "y"; check "the category must be one of the list" "$CODE" "400"
call $ST2 GET /campus/requests/$R1; check "another student cannot open the request" "$CODE" "403"
call $STU GET /campus/requests; check "students cannot list all requests" "$CODE" "403"
call $STU GET /campus/requests/mine; check "the raiser sees their own requests" "$(jq "map(select(.id==$R1))|length" <<<"$BODY")" "1"

echo "== M14 Assign, resolve, confirm, reopen"
call $OFF POST /campus/requests/$R1/assign "{\"assigneeId\":$SU}"; check "only campus staff can be assigned" "$CODE" "409"
call $STU POST /campus/requests/$R1/assign "{\"assigneeId\":$TU}"; check "students cannot assign" "$CODE" "403"
call $OFF POST /campus/requests/$R1/assign "{\"assigneeId\":$TU}"; check "the officer assigns the electrician" "$(jq -r '.status+" "+.assignedToName' <<<"$BODY")" "ASSIGNED Ravi Electrician"
call $TEC GET /campus/requests/assigned; check "the assignee sees it in their queue" "$(jq "map(select(.id==$R1))|length" <<<"$BODY")" "1"
call $STU POST /campus/requests/$R1/confirm; check "cannot confirm before it is resolved" "$CODE" "409"
call $TE2 POST /campus/requests/$R1/resolve '{"resolution":"x"}'; check "someone else on the team cannot resolve it" "$CODE" "403"
call $TEC POST /campus/requests/$R1/resolve '{"resolution":"Replaced capacitor"}'; check "the assignee resolves it" "$(jq -r '.status+" "+.resolution' <<<"$BODY")" "RESOLVED Replaced capacitor"
call $ST2 POST /campus/requests/$R1/reopen '{"reason":"x"}'; check "only the raiser can reopen" "$CODE" "403"
call $STU POST /campus/requests/$R1/reopen '{"reason":"Fan stopped again after an hour"}'
check "the raiser reopens: back with the same person" "$(jq -r '.status+" "+.assignedToName+" "+(.reopenCount|tostring)' <<<"$BODY")" "ASSIGNED Ravi Electrician 1"
call $TEC POST /campus/requests/$R1/resolve '{"resolution":"Replaced fan motor"}'
call $STU POST /campus/requests/$R1/confirm; check "the raiser confirms and the request closes" "$(jq -r .status <<<"$BODY")" "CLOSED"
check "history: raised, assigned, resolved, reopened, resolved, closed" "$(jq -r '.history|map(.event)|join(",")' <<<"$BODY")" "RAISED,ASSIGNED,RESOLVED,REOPENED,RESOLVED,CLOSED"
call $STU POST /campus/requests/$R1/cancel '{"reason":"x"}'; check "a closed request cannot be cancelled" "$CODE" "409"
call $FAC POST /campus/requests/$R2/cancel '{"reason":"Projector replaced by department"}'; check "the raiser cancels an open request" "$(jq -r .status <<<"$BODY")" "CANCELLED"
call $OFF GET "/campus/requests?status=CLOSED"; check "the officer filters by status" "$(jq "map(select(.id==$R1))|length" <<<"$BODY")" "1"
call $OFF GET "/campus/requests?overdue=true"; check "nothing just raised is overdue" "$(jq "map(select(.id==$R1 or .id==$R2))|length" <<<"$BODY")" "0"

echo "== M14 Facility bookings"
call $OFF POST /campus/facilities "{\"code\":\"KA$RUN\",\"name\":\"Main Auditorium\",\"kind\":\"AUDITORIUM\",\"capacity\":300}"; FAC1=$(id)
check "the officer adds a facility" "$CODE" "200"
call $STU POST /campus/facilities "{\"code\":\"KX$RUN\",\"name\":\"x\",\"kind\":\"OTHER\",\"capacity\":3}"; check "students cannot add facilities" "$CODE" "403"
book() { call $1 POST /campus/bookings "{\"facilityId\":$FAC1,\"purpose\":\"$2\",\"attendees\":$3,\"startsAt\":\"$4\",\"endsAt\":\"$5\"}"; }
book $FAC "Mechanical symposium" 250 2027-01-15T09:00 2027-01-15T13:00; B1=$(id); check "faculty request a booking" "$CODE $(jq -r .status <<<"$BODY")" "200 REQUESTED"
book $HOD "Department meeting" 80 2027-01-15T12:00 2027-01-15T14:00; check "an overlapping booking is refused" "$CODE $(jq -r '.detail|test("Clash")' <<<"$BODY")" "409 true"
book $HOD "Department meeting" 80 2027-01-15T13:00 2027-01-15T14:00; B2=$(id); check "a booking that starts when the other ends is fine" "$CODE" "200"
book $HOD "Convocation" 400 2027-01-16T09:00 2027-01-16T12:00; check "more attendees than seats is refused" "$CODE" "409"
book $HOD "Backwards" 10 2027-01-16T12:00 2027-01-16T09:00; check "a booking must end after it starts" "$CODE" "409"
book $STU "Club night" 50 2027-01-17T18:00 2027-01-17T20:00; check "students cannot book facilities" "$CODE" "403"
call $FAC POST /campus/bookings/$B1/approve '{}'; check "faculty cannot approve bookings" "$CODE" "403"
call $OFF POST /campus/bookings/$B1/approve '{"note":"AV team informed"}'; check "the officer approves" "$(jq -r .status <<<"$BODY")" "APPROVED"
call $OFF POST /campus/bookings/$B2/reject '{"reason":"Auditorium cleaning after the symposium"}'; check "the officer rejects with a reason" "$(jq -r .status <<<"$BODY")" "REJECTED"
call $OFF POST /campus/bookings/$B2/approve '{}'; check "a decided booking cannot be decided again" "$CODE" "409"
call $FAC GET "/campus/facilities/$FAC1/bookings?from=2027-01-15&to=2027-01-15"; check "the day's schedule shows only live bookings" "$(jq -r 'map(.purpose)|join(",")' <<<"$BODY")" "Mechanical symposium"
call $HOD POST /campus/bookings/$B1/cancel; check "someone else cannot cancel the booking" "$CODE" "403"
call $FAC POST /campus/bookings/$B1/cancel; check "the booker cancels" "$(jq -r .status <<<"$BODY")" "CANCELLED"
book $HOD "Department meeting" 80 2027-01-15T12:00 2027-01-15T14:00; check "the freed slot can be booked again" "$CODE" "200"

echo "== M14 Staff list for assignment (screens)"
call $OFF GET /campus/staff; check "the officer sees campus staff with their open requests" "$(jq -r "map(select(.id==$TU))[0].fullName" <<<"$BODY")" "Ravi Electrician"
call $STU GET /campus/staff; check "students cannot list campus staff" "$CODE" "403"

echo
echo "Result: $PASS passed, $FAIL failed"
[[ $FAIL -eq 0 ]]
