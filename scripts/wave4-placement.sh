#!/usr/bin/env bash
# Phase 2 wave 4 (M16): verify placement drives with eligibility from published results, round-by-round selection,
# the one-offer policy with dream drives, and internships signed off by a faculty mentor.
# Synthetic data only.   API=http://localhost:8080/api ./scripts/wave4-placement.sh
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

echo "== Setup (run $RUN)"
ADMIN=$(login admin "$ADMIN_PASSWORD"); [[ "$ADMIN" != null && -n "$ADMIN" ]] || { echo "admin login failed"; exit 1; }
call $ADMIN POST /master/campuses "{\"code\":\"PC$RUN\",\"name\":\"Placement Campus\"}"; CAMPUS=$(id)
call $ADMIN POST /master/schools "{\"code\":\"PS$RUN\",\"name\":\"School of Computing\",\"campus\":{\"id\":$CAMPUS}}"; SCHOOL=$(id)
call $ADMIN POST /master/departments "{\"code\":\"PD$RUN\",\"name\":\"Computing\",\"school\":{\"id\":$SCHOOL}}"; DEPT=$(id)
prog() { call $ADMIN POST /master/programs "{\"code\":\"$1$RUN\",\"name\":\"$2\",\"level\":\"UG\",\"durationYears\":4,\"department\":{\"id\":$DEPT}}"; local p; p=$(id)
  call $ADMIN POST /master/regulations "{\"code\":\"R$1$RUN\",\"name\":\"Regulation 2026\",\"program\":{\"id\":$p},\"effectiveFrom\":\"2026-06-01\"}"; echo $p; }
PROG=$(prog BC "B.Tech Computing"); PROG2=$(prog BM "B.Tech Mechanical")
call $ADMIN POST /master/academic-years "{\"code\":\"PY$RUN\",\"startDate\":\"2026-07-01\",\"endDate\":\"2027-06-30\",\"current\":false}"; AY=$(id)
call $ADMIN POST /master/courses "{\"code\":\"PX$RUN\",\"title\":\"Algorithms\",\"credits\":4,\"courseType\":\"THEORY\",\"department\":{\"id\":$DEPT}}"; COURSE=$(id)
[[ "$PROG" =~ ^[0-9]+$ && "$PROG2" =~ ^[0-9]+$ && "$AY" =~ ^[0-9]+$ && "$COURSE" =~ ^[0-9]+$ ]] || { echo "setup failed: $BODY"; exit 1; }
mkuser() { call $ADMIN POST /admin/users "{\"username\":\"$1\",\"password\":\"Pl@123456\",\"fullName\":\"$2\",\"userType\":\"$3\",\"uniqueId\":\"PU$RUN-$1\",\"departmentId\":$DEPT,\"roles\":[\"$4\"],\"mustChangePassword\":false}"; id; }
TPOID=$(mkuser tpo$RUN "Placement Officer" STAFF PLACEMENT); mkuser coe$RUN "Controller" STAFF COE >/dev/null; mkuser ev$RUN "Evaluator" FACULTY EVALUATOR >/dev/null
MENTOR=$(mkuser mn$RUN "Dr Meera Iyer" FACULTY FACULTY); OTHERFAC=$(mkuser of$RUN "Dr Ravi Rao" FACULTY FACULTY)
TPO=$(login tpo$RUN Pl@123456); COE=$(login coe$RUN Pl@123456); EVAL=$(login ev$RUN Pl@123456); MEN=$(login mn$RUN Pl@123456); OFAC=$(login of$RUN Pl@123456)
SIDS=(); STOK=()
admit() {
  call $ADMIN POST /admissions/applications "{\"fullName\":\"Placement Student $1\",\"email\":\"p$1.$RUN@applicant.example\",\"programId\":$2,\"academicYearId\":$AY}"
  call $ADMIN POST /admissions/applications/$(id)/admit '{"reason":"Placement setup"}'
  SIDS+=($(jq -r .student.studentId <<<"$BODY")); local u p t; u=$(jq -r .student.username <<<"$BODY"); p=$(jq -r .student.temporaryPassword <<<"$BODY")
  t=$(login "$u" "$p"); STOK+=($(curl -s -X POST "$API/auth/change-password" -H "Authorization: Bearer $t" -H 'Content-Type: application/json' -d "{\"currentPassword\":\"$p\",\"newPassword\":\"Job$1@Stud2x\"}" | jq -r .accessToken))
}
admit 1 $PROG; admit 2 $PROG; admit 3 $PROG; admit 4 $PROG2; admit 5 $PROG
S1=${SIDS[0]}; S2=${SIDS[1]}; S3=${SIDS[2]}; S4=${SIDS[3]}
ST1=${STOK[0]}; ST2=${STOK[1]}; ST3=${STOK[2]}; ST4=${STOK[3]}; ST5=${STOK[4]}

# published results (M09): student 1 scores 95 (O, 10), student 2 scores 65 (B+, 7), student 3 scores 30 (F, a backlog)
call $COE POST /exams "{\"code\":\"PE$RUN\",\"name\":\"Algorithms end-semester\",\"courseId\":$COURSE,\"academicYearId\":$AY,\"examDate\":\"2026-12-01\",\"parts\":[{\"partCode\":\"Q1\",\"maxMarks\":100}]}"
EXAM=$(id); PART=$(jq -r '.parts[0].id' <<<"$BODY")
call $COE POST /exams/$EXAM/registrations "{\"studentIds\":[$S1,$S2,$S3]}"; REGS=($(jq -r '.[].id' <<<"$BODY"))
SCR=()
for i in 0 1 2; do
  call $COE POST /exams/$EXAM/scripts "{\"registrationId\":${REGS[$i]},\"barcode\":\"PB$RUN-$i\",\"pageCount\":4}"; s=$(id); SCR+=($s)
  call $COE PUT /exams/scripts/$s/segments "{\"segments\":[{\"questionPartId\":$PART,\"pageFrom\":1,\"pageTo\":4}]}"
done
call $COE POST /exams/scripts/assign "{\"scriptIds\":[${SCR[0]},${SCR[1]},${SCR[2]}],\"evaluator\":\"ev$RUN\"}"
MARKS=(95 65 30)
for i in 0 1 2; do
  call $EVAL GET /exams/scripts/${SCR[$i]}; seg=$(jq -r '.segments[0].id' <<<"$BODY")
  call $EVAL PUT /exams/scripts/${SCR[$i]}/marks "{\"marks\":[{\"segmentId\":$seg,\"marks\":${MARKS[$i]}}]}"
  call $COE POST /exams/scripts/${SCR[$i]}/approve '{}'
done
call $COE POST /exams/$EXAM/release '{"reason":"Placement setup"}'
call $COE GET "/results?examId=$EXAM"
check "setup: results published O, B+, F" "$(jq -r 'sort_by(.studentId)|map(.grade)|join(",")' <<<"$BODY")" "O,B+,F"

echo "== M16 Standing from published results"
call $ST1 GET /placement/eligibility/me; check "student 1: CGPA 10.00, no backlogs" "$(jq -r '"\(.cgpa) \(.backlogs)"' <<<"$BODY")" "10.00 0"
call $ST2 GET /placement/eligibility/me; check "student 2: CGPA 7.00" "$(jq -r .cgpa <<<"$BODY")" "7.00"
call $ST3 GET /placement/eligibility/me; check "student 3: CGPA 0.00 with 1 backlog" "$(jq -r '"\(.cgpa) \(.backlogs)"' <<<"$BODY")" "0.00 1"
call $ST5 GET /placement/eligibility/me; check "student 5 has no published results yet" "$(jq -r .cgpa <<<"$BODY")" "null"

echo "== M16 Companies and drives"
call $TPO POST /placement/companies '{"name":"Synthetic Systems Pvt Ltd '$RUN'","sector":"Software"}'; CO1=$(id); check "the placement office registers a company" "$CODE" "200"
call $TPO POST /placement/companies '{"name":"synthetic systems pvt ltd '$RUN'"}'; check "company names are unique" "$CODE" "409"
call $ST1 POST /placement/companies '{"name":"Student Co '$RUN'"}'; check "students cannot register companies" "$CODE" "403"
call $TPO POST /placement/companies '{"name":"Example Analytics '$RUN'","sector":"Analytics"}'; CO2=$(id)
drive() { # company kind title package minCgpa maxBacklogs dream programs rounds
  call $TPO POST /placement/drives "{\"companyId\":$1,\"kind\":\"$2\",\"roleTitle\":\"$3\",\"packageAmount\":$4,\"minSemester\":1,\"minCgpa\":$5,\"maxBacklogs\":$6,\"applyBy\":\"$LATER\",\"dream\":$7,\"programIds\":[$8],\"rounds\":[$9]}"; }
drive $CO1 PLACEMENT "Software Engineer" 900000 6.5 0 false $PROG '"Aptitude test","Technical interview"'; D1=$(id)
check "a placement drive opens with 2 rounds" "$CODE $(jq -r '"\(.driveNo|test("^DRV-")) \(.rounds|length) \(.status)"' <<<"$BODY")" "200 true 2 OPEN"
drive $CO2 PLACEMENT "Research Engineer" 2400000 8 0 true $PROG '"Technical interview"'; D2=$(id)
drive $CO2 PLACEMENT "Data Analyst" 600000 null null false "$PROG,$PROG2" '"HR interview"'; D3=$(id)
drive $CO1 INTERNSHIP "Summer Intern" 25000 null null false $PROG '"Interview"'; D4=$(id)
call $TPO POST /placement/drives "{\"companyId\":$CO1,\"kind\":\"PLACEMENT\",\"roleTitle\":\"Late\",\"packageAmount\":1,\"minSemester\":1,\"applyBy\":\"2020-01-01\",\"dream\":false,\"programIds\":[$PROG],\"rounds\":[\"x\"]}"
check "an apply-by date in the past is refused" "$CODE" "409"
call $TPO POST /placement/drives "{\"companyId\":$CO1,\"kind\":\"PLACEMENT\",\"roleTitle\":\"No rounds\",\"packageAmount\":1,\"minSemester\":1,\"applyBy\":\"$LATER\",\"dream\":false,\"programIds\":[$PROG],\"rounds\":[]}"
check "a drive needs at least one round" "$CODE" "400"

echo "== M16 Eligibility"
call $ST1 GET /placement/drives/$D1; check "student 1 is eligible for drive 1" "$(jq -r '.ineligibleBecause|length' <<<"$BODY")" "0"
call $ST3 GET /placement/drives/$D1; check "student 3 is told the CGPA and backlog rules" "$(jq -r '.ineligibleBecause|map(test("CGPA|backlog"))|join(",")' <<<"$BODY")" "true,true"
call $ST3 POST /placement/drives/$D1/apply; check "student 3 cannot apply" "$CODE $(jq -r '.detail|test("CGPA of 6.5")' <<<"$BODY")" "409 true"
call $ST4 POST /placement/drives/$D1/apply; check "a student of another program cannot apply" "$CODE $(jq -r '.detail|test("program")' <<<"$BODY")" "409 true"
call $ST5 POST /placement/drives/$D1/apply; check "a student without results does not meet a CGPA rule" "$CODE $(jq -r '.detail|test("no published results")' <<<"$BODY")" "409 true"
call $ST4 POST /placement/drives/$D3/apply; check "the other program can apply to a drive open to it" "$CODE" "200"
call $ST2 POST /placement/drives/$D2/apply; check "the dream drive's CGPA 8 rule keeps out student 2" "$CODE" "409"
call $TPO POST /placement/drives/$D1/apply; check "only students apply" "$CODE" "403"

echo "== M16 Applications and rounds"
call $ST1 POST /placement/drives/$D1/apply; A1=$(id); check "student 1 applies with CGPA recorded" "$CODE $(jq -r '"\(.status) \(.cgpaAtApply) \(.nextRound)"' <<<"$BODY")" "200 APPLIED 10.00 Aptitude test"
call $ST1 POST /placement/drives/$D1/apply; check "a student applies to a drive only once" "$CODE" "409"
call $ST2 POST /placement/drives/$D1/apply; A2=$(id); check "student 2 applies" "$CODE" "200"
call $TPO POST /placement/applications/$A1/offer; check "no offer before the rounds are cleared" "$CODE" "409"
call $TPO POST /placement/applications/$A1/advance; check "student 1 clears the aptitude test" "$(jq -r '"\(.status) \(.roundsCleared) \(.nextRound)"' <<<"$BODY")" "IN_PROCESS 1 Technical interview"
call $TPO POST /placement/applications/$A1/advance; check "student 1 clears the technical interview" "$(jq -r '"\(.roundsCleared)/\(.totalRounds)"' <<<"$BODY")" "2/2"
call $TPO POST /placement/applications/$A1/advance; check "there is no third round" "$CODE" "409"
call $ST1 POST /placement/applications/$A1/advance; check "students cannot advance themselves" "$CODE" "403"
call $TPO POST /placement/applications/$A2/reject '{"note":"Not shortlisted after aptitude"}'; check "student 2 is rejected" "$(jq -r .status <<<"$BODY")" "REJECTED"
call $TPO POST /placement/applications/$A2/advance; check "a rejected application stays closed" "$CODE" "409"
call $TPO POST /placement/applications/$A1/offer; check "an offer follows the last round" "$(jq -r .status <<<"$BODY")" "OFFERED"
call $ST2 POST /placement/applications/$A1/accept; check "another student cannot accept the offer" "$CODE" "403"
call $TPO POST /placement/drives/$D1/complete; check "a drive with an open offer cannot be completed" "$CODE" "409"
call $ST1 POST /placement/applications/$A1/accept; check "student 1 accepts the offer" "$(jq -r .status <<<"$BODY")" "ACCEPTED"
call $TPO POST /placement/drives/$D1/complete; check "the drive is completed" "$(jq -r .status <<<"$BODY")" "COMPLETED"
call $TPO POST /placement/drives/$D1/close; check "a completed drive cannot be reopened or closed" "$CODE" "409"

echo "== M16 One-offer policy"
call $ST1 GET /placement/eligibility/me; check "student 1 now holds an accepted placement" "$(jq -r .acceptedPlacement <<<"$BODY")" "true"
call $ST1 POST /placement/drives/$D3/apply; check "student 1 cannot apply to a regular drive" "$CODE $(jq -r '.detail|test("only dream drives")' <<<"$BODY")" "409 true"
call $ST1 POST /placement/drives/$D2/apply; A3=$(id); check "student 1 can still apply to the dream drive" "$CODE" "200"
call $TPO POST /placement/applications/$A3/advance; call $TPO POST /placement/applications/$A3/offer
call $ST1 POST /placement/applications/$A3/accept; check "the dream offer can be accepted" "$(jq -r .status <<<"$BODY")" "ACCEPTED"
call $ST1 POST /placement/drives/$D4/apply; A4=$(id); check "internship drives stay open to placed students" "$CODE" "200"
call $ST1 POST /placement/applications/$A4/withdraw; check "a student can withdraw before an offer" "$(jq -r .status <<<"$BODY")" "WITHDRAWN"
call $ST1 POST /placement/applications/$A4/withdraw; check "a withdrawn application cannot be withdrawn again" "$CODE" "409"

echo "== M16 Internships"
call $ST2 POST /placement/drives/$D4/apply; A5=$(id); call $TPO POST /placement/applications/$A5/advance; call $TPO POST /placement/applications/$A5/offer
call $ST2 POST /placement/applications/$A5/decline; check "an offer can be declined" "$(jq -r .status <<<"$BODY")" "DECLINED"
intern() { call $1 POST /placement/internships "{\"organisation\":\"$2\",\"title\":\"Summer Intern\",\"startsOn\":\"2027-05-01\",\"endsOn\":\"$3\",\"mentorId\":$4${5:+,\"applicationId\":$5}}"; }
intern $ST2 "Synthetic Systems" 2027-06-30 $MENTOR $A5; check "a declined offer cannot be linked to an internship" "$CODE" "409"
intern $ST2 "Synthetic Systems" 2027-06-30 $TPOID; check "the mentor must be faculty" "$CODE" "409"
intern $ST2 "Synthetic Systems" 2027-04-30 $MENTOR; check "the internship must end after it starts" "$CODE" "409"
intern $ST2 "Synthetic Systems" 2027-06-30 $MENTOR; IN1=$(id); check "student 2 records an internship with a mentor" "$CODE $(jq -r '"\(.status) \(.mentorName)"' <<<"$BODY")" "200 ONGOING Dr Meera Iyer"
intern $TPO "X" 2027-06-30 $MENTOR; check "only students record internships" "$CODE" "403"
call $MEN GET /placement/internships; check "the mentor sees the internship" "$(jq -r "map(select(.id==$IN1))|length" <<<"$BODY")" "1"
call $OFAC GET /placement/internships; check "another faculty member does not" "$(jq -r "map(select(.id==$IN1))|length" <<<"$BODY")" "0"
call $OFAC POST /placement/internships/$IN1/complete '{"grade":"A"}'; check "only the mentor signs off" "$CODE" "403"
call $MEN POST /placement/internships/$IN1/complete '{"grade":"Z"}'; check "the grade must be on the scale" "$CODE" "400"
call $MEN POST /placement/internships/$IN1/complete '{"grade":"A+","remarks":"Delivered the reporting module"}'; check "the mentor completes it with a grade" "$(jq -r '"\(.status) \(.grade)"' <<<"$BODY")" "COMPLETED A+"
call $MEN POST /placement/internships/$IN1/complete '{"grade":"O"}'; check "a completed internship cannot be signed off twice" "$CODE" "409"

echo "== M16 Reporting and access"
call $TPO GET /placement/drives/$D1/applications; check "the office sees drive 1's applicants" "$(jq -r 'map(.status)|join(",")' <<<"$BODY")" "ACCEPTED,REJECTED"
call $ST1 GET /placement/drives/$D1/applications; check "students cannot list applicants" "$CODE" "403"
call $ST1 GET /placement/applications/mine; check "student 1 sees their 3 applications" "$(jq length <<<"$BODY")" "3"
call $TPO GET /placement/report
check "report: drive 1 had 2 applicants, 1 offer, 1 accepted" "$(jq -r ".drives[]|select(.driveNo==\"DRV-$(printf %05d $D1)\")|\"\(.applied) \(.offered) \(.accepted)\"" <<<"$BODY")" "2 1 1"
check "report: the highest accepted package so far is at least 2400000" "$(jq -r '.placement.highestPackage|tonumber >= 2400000' <<<"$BODY")" "true"
call $ST1 GET /placement/report; check "students cannot read the report" "$CODE" "403"

echo
echo "Result: $PASS passed, $FAIL failed"
[[ $FAIL -eq 0 ]]
