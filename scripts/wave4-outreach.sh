#!/usr/bin/env bash
# Phase 2 wave 4 (M21): verify outreach and extension activities (proposal, approval, participation hours, evidence,
# verification) and that verified outreach is traced into M18 accreditation reporting.
# Synthetic data only.   API=http://localhost:8080/api ./scripts/wave4-outreach.sh
# Synthetic data only.   API=http://localhost:8080/api ./scripts/pbas.sh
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
TODAY=$(date +%F); FROM=$(date -d '-30 days' +%F); TO=$(date -d '+30 days' +%F)

echo "== Setup (run $RUN)"
ADMIN=$(login admin "$ADMIN_PASSWORD"); [[ "$ADMIN" != null && -n "$ADMIN" ]] || { echo "admin login failed"; exit 1; }
call $ADMIN POST /master/campuses "{\"code\":\"OC$RUN\",\"name\":\"Outreach Campus\"}"; CAMPUS=$(id)
call $ADMIN POST /master/schools "{\"code\":\"OS$RUN\",\"name\":\"School of Social Sciences\",\"campus\":{\"id\":$CAMPUS}}"; SCHOOL=$(id)
call $ADMIN POST /master/departments "{\"code\":\"OD$RUN\",\"name\":\"Social Work $RUN\",\"school\":{\"id\":$SCHOOL}}"; DEPT=$(id)
call $ADMIN POST /master/programs "{\"code\":\"OW$RUN\",\"name\":\"BSW\",\"level\":\"UG\",\"durationYears\":3,\"department\":{\"id\":$DEPT}}"; PROG=$(id)
call $ADMIN POST /master/regulations "{\"code\":\"OR$RUN\",\"name\":\"Regulation 2026\",\"program\":{\"id\":$PROG},\"effectiveFrom\":\"2026-06-01\"}"
call $ADMIN POST /master/academic-years "{\"code\":\"OY$RUN\",\"startDate\":\"2026-07-01\",\"endDate\":\"2027-06-30\",\"current\":false}"; AY=$(id)
[[ "$PROG" =~ ^[0-9]+$ && "$AY" =~ ^[0-9]+$ ]] || { echo "setup failed: $BODY"; exit 1; }
mkuser() { call $ADMIN POST /admin/users "{\"username\":\"$1\",\"password\":\"Ou@123456\",\"fullName\":\"$2\",\"userType\":\"$3\",\"uniqueId\":\"OU$RUN-$1\",\"departmentId\":$DEPT,\"roles\":$4,\"mustChangePassword\":false}"; id; }
ORG=$(mkuser og$RUN "Dr Lata Joshi" FACULTY '["FACULTY"]'); OC=$(mkuser oc$RUN "NSS Coordinator" STAFF '["OUTREACH"]'); OC2=$(mkuser od$RUN "Extension Coordinator" FACULTY '["OUTREACH","FACULTY"]')
IQID=$(mkuser iq$RUN "IQAC" STAFF '["IQAC"]'); IQ2ID=$(mkuser iy$RUN "IQAC Member" STAFF '["IQAC"]')
OG=$(login og$RUN Ou@123456); CO=$(login oc$RUN Ou@123456); CO2=$(login od$RUN Ou@123456); IQ=$(login iq$RUN Ou@123456); IQ2=$(login iy$RUN Ou@123456)
SIDS=(); STOK=()
for n in 1 2 3; do
  call $ADMIN POST /admissions/applications "{\"fullName\":\"Volunteer $n\",\"email\":\"o$n.$RUN@applicant.example\",\"programId\":$PROG,\"academicYearId\":$AY}"
  call $ADMIN POST /admissions/applications/$(id)/admit '{"reason":"Outreach setup"}'
  SIDS+=($(jq -r .student.studentId <<<"$BODY")); u=$(jq -r .student.username <<<"$BODY"); p=$(jq -r .student.temporaryPassword <<<"$BODY")
  t=$(login "$u" "$p"); STOK+=($(curl -s -X POST "$API/auth/change-password" -H "Authorization: Bearer $t" -H 'Content-Type: application/json' -d "{\"currentPassword\":\"$p\",\"newPassword\":\"Nss$n@Stud2x\"}" | jq -r .accessToken))
done
S1=${SIDS[0]}; S2=${SIDS[1]}; S3=${SIDS[2]}

echo "== M21 Proposal and approval"
act() { call $1 POST /outreach/activities "{\"title\":\"$2\",\"kind\":\"$3\",\"partner\":\"Synthetic Village Panchayat\",\"location\":\"Synthetic Village\",\"heldOn\":\"$4\"}"; }
act $OG "Village health camp $RUN" NSS $TODAY; A1=$(id); check "faculty propose an NSS activity" "$CODE $(jq -r '"\(.activityNo|test("^OA-")) \(.status)"' <<<"$BODY")" "200 true PROPOSED"
act $OG "Late" NSS 2020-01-01; check "an activity in the past cannot be proposed" "$CODE" "409"
act ${STOK[0]} "Student plan" NSS $TODAY; check "students do not organise activities" "$CODE" "403"
act $OG "Literacy drive $RUN" EXTENSION $TODAY; A2=$(id)
act $OG "Road safety week $RUN" AWARENESS $TODAY; A3=$(id)
act $CO2 "Tree planting $RUN" COMMUNITY $TODAY; A4=$(id)
call $OG POST /outreach/activities/$A1/decision '{"approve":true}'; check "organisers cannot approve" "$CODE" "403"
call $CO2 POST /outreach/activities/$A4/decision '{"approve":true}'; check "a coordinator cannot approve their own activity" "$CODE" "403"
call $CO POST /outreach/activities/$A3/decision '{"approve":false}'; check "a rejection needs a reason" "$CODE" "409"
call $CO POST /outreach/activities/$A3/decision '{"approve":false,"note":"Overlaps with the university programme"}'; check "the coordinator rejects one" "$(jq -r .status <<<"$BODY")" "REJECTED"
for a in $A1 $A2; do call $CO POST /outreach/activities/$a/decision '{"approve":true}'; done; check "and approves the others" "$(jq -r .status <<<"$BODY")" "APPROVED"
call $CO POST /outreach/activities/$A1/decision '{"approve":true}'; check "a decision is made once" "$CODE" "409"

echo "== M21 Participation, evidence and verification"
parts() { call $OG PUT /outreach/activities/$1/participants "{\"participants\":$2}"; }
parts $A3 "[{\"studentId\":$S1,\"hours\":3}]"; check "a rejected activity takes no participants" "$CODE" "409"
parts $A1 "[{\"studentId\":$S1,\"hours\":6},{\"studentId\":$S1,\"hours\":2}]"; check "a student is listed once" "$CODE" "409"
parts $A1 "[{\"studentId\":$S1,\"hours\":30}]"; check "hours are at most 24 a day" "$CODE" "400"
parts $A1 "[{\"studentId\":$S1,\"hours\":6},{\"studentId\":$S2,\"hours\":6},{\"studentId\":$S3,\"hours\":4}]"; check "3 volunteers recorded, 16 hours" "$(jq -r '"\(.participantCount) \(.totalHours)"' <<<"$BODY")" "3 16.0"
call $CO PUT /outreach/activities/$A1/participants "{\"participants\":[{\"studentId\":$S1,\"hours\":1}]}"; check "only the organiser records participants" "$CODE" "403"
call $OG POST /outreach/activities/$A1/complete '{"report":"Screened 140 residents"}'; check "completion needs evidence" "$CODE $(jq -r '.detail|test("evidence")' <<<"$BODY")" "409 true"
call $OG POST /outreach/activities/$A1/evidence '{"title":"Attendance sheet and photos","reference":"docs/nss/health-camp.pdf"}'
call $OG POST /outreach/activities/$A1/complete '{"report":"Screened 140 residents; 12 referred to the district hospital"}'; check "the organiser completes it" "$(jq -r .status <<<"$BODY")" "COMPLETED"
parts $A1 "[{\"studentId\":$S1,\"hours\":6}]"; check "a completed activity's list is fixed" "$CODE" "409"
call ${STOK[0]} GET /outreach/me; check "unverified hours do not count yet" "$(jq -r .totalHours <<<"$BODY")" "0"
call $CO POST /outreach/activities/$A1/verify '{"approve":false}'; check "sending back needs a reason" "$CODE" "409"
call $CO POST /outreach/activities/$A1/verify '{"approve":false,"note":"Add the panchayat letter"}'; check "the coordinator sends it back" "$(jq -r .status <<<"$BODY")" "APPROVED"
call $OG POST /outreach/activities/$A1/evidence '{"title":"Panchayat letter","reference":"docs/nss/letter.pdf"}'
call $OG POST /outreach/activities/$A1/complete '{"report":"Screened 140 residents; 12 referred to the district hospital"}'
call $CO POST /outreach/activities/$A1/verify '{"approve":true}'; check "then verifies it" "$(jq -r '"\(.status) \(.evidence|length)"' <<<"$BODY")" "VERIFIED 2"
check "the log keeps every step" "$(jq -r '[.history[].event]|join(",")' <<<"$BODY")" "PROPOSED,APPROVED,PARTICIPANTS,COMPLETED,SENT_BACK,COMPLETED,VERIFIED"
parts $A2 "[{\"studentId\":$S1,\"hours\":3}]"; call $OG POST /outreach/activities/$A2/evidence '{"title":"Register","reference":"docs/ext/literacy.pdf"}'
call $OG POST /outreach/activities/$A2/complete '{"report":"40 adults enrolled"}'; call $CO POST /outreach/activities/$A2/verify '{"approve":true}'
call ${STOK[0]} GET /outreach/me; check "volunteer 1's extension record: 2 activities, 9 hours" "$(jq -r '"\(.activities|length) \(.totalHours)"' <<<"$BODY")" "2 9.0"
call ${STOK[2]} GET /outreach/me; check "volunteer 3: 4 hours" "$(jq -r .totalHours <<<"$BODY")" "4.0"
call ${STOK[0]} GET /outreach/activities/$A1; check "students see a verified activity without the volunteer list" "$CODE $(jq -r 'has("participants")' <<<"$BODY")" "200 false"
call ${STOK[0]} GET /outreach/activities/$A4; check "but not one still awaiting approval" "$CODE" "403"

echo "== M21 Outreach traced into accreditation reporting (M18)"
call $IQ POST /accreditation/cycles "{\"framework\":\"NAAC\",\"title\":\"NAAC outreach $RUN\",\"academicYearId\":$AY,\"departmentId\":$DEPT,\"periodFrom\":\"$FROM\",\"periodTo\":\"$TO\"}"; CY=$(id)
call $IQ POST /accreditation/cycles/$CY/metrics "{\"code\":\"3.4.3\",\"title\":\"Extension and outreach programmes\",\"source\":\"OUTREACH_ACTIVITIES\",\"ownerId\":$OC}"; M=$(id)
call $CO POST /accreditation/metrics/$M/compute
check "2 verified activities, traced to their numbers with 19 hours" "$(jq -r '"\(.value) \(.unit) \(.trace.activities|map(.activityNo)|length) \(.trace.hours)"' <<<"$BODY")" "2.00 count 2 19.0"
check "the rejected and unverified activities are left out" "$(jq -r '[.trace.activities[].kind]|join(",")' <<<"$BODY")" "NSS,EXTENSION"
call $CO POST /accreditation/metrics/$M/submit; call $IQ POST /accreditation/metrics/$M/review '{"approve":true}'; call $IQ POST /accreditation/cycles/$CY/submit
call $IQ GET /accreditation/cycles/$CY/report; check "the submitted cycle report carries the outreach trace" "$(jq -r '"\(.status) \(.metrics[0].trace.participations)"' <<<"$BODY")" "SUBMITTED 4"
call $CO GET /outreach/report; check "outreach report counts the verified NSS camp" "$(jq -r ".byDepartment[]|select(.department==\"Social Work $RUN\")|\"\(.activities) \(.hours)\"" <<<"$BODY")" "2 19.0"
call ${STOK[0]} GET /outreach/report; check "students cannot read the report" "$CODE" "403"

echo
echo "Result: $PASS passed, $FAIL failed"
[[ $FAIL -eq 0 ]]
