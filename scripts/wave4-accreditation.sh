#!/usr/bin/env bash
# Phase 2 wave 4 (M18): verify accreditation metrics computed from approved ERP records (results, placements,
# internships, research grants and verified publications), each traced to its sources, with IQAC approval.
# Synthetic data only.   API=http://localhost:8080/api ./scripts/wave4-accreditation.sh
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
FROM=$(date -d '-180 days' +%F); TO=$(date -d '+180 days' +%F); TODAY=$(date +%F); YEAR=$(date +%Y)

echo "== Setup (run $RUN)"
ADMIN=$(login admin "$ADMIN_PASSWORD"); [[ "$ADMIN" != null && -n "$ADMIN" ]] || { echo "admin login failed"; exit 1; }
call $ADMIN POST /master/campuses "{\"code\":\"AC$RUN\",\"name\":\"Accreditation Campus\"}"; CAMPUS=$(id)
call $ADMIN POST /master/schools "{\"code\":\"AS$RUN\",\"name\":\"School of Engineering\",\"campus\":{\"id\":$CAMPUS}}"; SCHOOL=$(id)
call $ADMIN POST /master/departments "{\"code\":\"AD$RUN\",\"name\":\"Electronics $RUN\",\"school\":{\"id\":$SCHOOL}}"; DEPT=$(id)
call $ADMIN POST /master/programs "{\"code\":\"BE$RUN\",\"name\":\"B.Tech Electronics\",\"level\":\"UG\",\"durationYears\":4,\"department\":{\"id\":$DEPT}}"; PROG=$(id)
call $ADMIN POST /master/regulations "{\"code\":\"RA$RUN\",\"name\":\"Regulation 2026\",\"program\":{\"id\":$PROG},\"effectiveFrom\":\"2026-06-01\"}"
call $ADMIN POST /master/academic-years "{\"code\":\"AY$RUN\",\"startDate\":\"2026-07-01\",\"endDate\":\"2027-06-30\",\"current\":false}"; AY=$(id)
call $ADMIN POST /master/academic-years "{\"code\":\"AZ$RUN\",\"startDate\":\"2027-07-01\",\"endDate\":\"2028-06-30\",\"current\":false}"; AY2=$(id)
call $ADMIN POST /master/courses "{\"code\":\"EC$RUN\",\"title\":\"Signals\",\"credits\":4,\"courseType\":\"THEORY\",\"department\":{\"id\":$DEPT}}"; COURSE=$(id)
[[ "$PROG" =~ ^[0-9]+$ && "$AY" =~ ^[0-9]+$ && "$COURSE" =~ ^[0-9]+$ ]] || { echo "setup failed: $BODY"; exit 1; }
mkuser() { call $ADMIN POST /admin/users "{\"username\":\"$1\",\"password\":\"Ac@123456\",\"fullName\":\"$2\",\"userType\":\"$3\",\"uniqueId\":\"AU$RUN-$1\",\"departmentId\":$DEPT,\"roles\":[\"$4\"],\"mustChangePassword\":false}"; id; }
IQID=$(mkuser iq$RUN "IQAC Coordinator" STAFF IQAC); IQ2ID=$(mkuser iy$RUN "IQAC Member" STAFF IQAC)
HODID=$(mkuser hd$RUN "Dr Kiran Rao" FACULTY HOD); FACID=$(mkuser fa$RUN "Dr Asha Menon" FACULTY FACULTY)
mkuser tp$RUN "Placement Officer" STAFF PLACEMENT >/dev/null; mkuser co$RUN "Controller" STAFF COE >/dev/null; mkuser ev$RUN "Evaluator" FACULTY EVALUATOR >/dev/null; mkuser ro$RUN "Research Office" STAFF RESEARCH >/dev/null
IQ=$(login iq$RUN Ac@123456); IQ2=$(login iy$RUN Ac@123456); HOD=$(login hd$RUN Ac@123456); FAC=$(login fa$RUN Ac@123456)
TPO=$(login tp$RUN Ac@123456); COE=$(login co$RUN Ac@123456); EVAL=$(login ev$RUN Ac@123456); RO=$(login ro$RUN Ac@123456)
SIDS=(); STOK=()
for n in 1 2 3 4; do
  call $ADMIN POST /admissions/applications "{\"fullName\":\"Accreditation Student $n\",\"email\":\"a$n.$RUN@applicant.example\",\"programId\":$PROG,\"academicYearId\":$AY}"
  call $ADMIN POST /admissions/applications/$(id)/admit '{"reason":"Accreditation setup"}'
  SIDS+=($(jq -r .student.studentId <<<"$BODY")); u=$(jq -r .student.username <<<"$BODY"); p=$(jq -r .student.temporaryPassword <<<"$BODY")
  t=$(login "$u" "$p"); STOK+=($(curl -s -X POST "$API/auth/change-password" -H "Authorization: Bearer $t" -H 'Content-Type: application/json' -d "{\"currentPassword\":\"$p\",\"newPassword\":\"Nba$n@Stud2x\"}" | jq -r .accessToken))
done
# approved marks released as results: 95, 65, 30, 50 out of 100, so 3 of 4 pass
call $COE POST /exams "{\"code\":\"AE$RUN\",\"name\":\"Signals end-semester\",\"courseId\":$COURSE,\"academicYearId\":$AY,\"examDate\":\"2026-12-01\",\"parts\":[{\"partCode\":\"Q1\",\"maxMarks\":100}]}"
EXAM=$(id); PART=$(jq -r '.parts[0].id' <<<"$BODY")
call $COE POST /exams/$EXAM/registrations "{\"studentIds\":[${SIDS[0]},${SIDS[1]},${SIDS[2]},${SIDS[3]}]}"; REGS=($(jq -r '.[].id' <<<"$BODY"))
SCR=(); MARKS=(95 65 30 50)
for i in 0 1 2 3; do
  call $COE POST /exams/$EXAM/scripts "{\"registrationId\":${REGS[$i]},\"barcode\":\"AB$RUN-$i\",\"pageCount\":2}"; s=$(id); SCR+=($s)
  call $COE PUT /exams/scripts/$s/segments "{\"segments\":[{\"questionPartId\":$PART,\"pageFrom\":1,\"pageTo\":2}]}"
done
call $COE POST /exams/scripts/assign "{\"scriptIds\":[${SCR[0]},${SCR[1]},${SCR[2]},${SCR[3]}],\"evaluator\":\"ev$RUN\"}"
for i in 0 1 2 3; do
  call $EVAL GET /exams/scripts/${SCR[$i]}; seg=$(jq -r '.segments[0].id' <<<"$BODY")
  call $EVAL PUT /exams/scripts/${SCR[$i]}/marks "{\"marks\":[{\"segmentId\":$seg,\"marks\":${MARKS[$i]}}]}"
  call $COE POST /exams/scripts/${SCR[$i]}/approve '{}'
done
call $COE POST /exams/$EXAM/release '{"reason":"Accreditation setup"}'
call $COE GET "/results?examId=$EXAM"; check "setup: 4 results published" "$(jq length <<<"$BODY")" "4"
# placements: students 1 and 2 apply, student 1 is placed; student 2 completes an internship
call $TPO POST /placement/companies '{"name":"Accreditation Labs '$RUN'"}'; CO=$(id)
call $TPO POST /placement/drives "{\"companyId\":$CO,\"kind\":\"PLACEMENT\",\"roleTitle\":\"Design Engineer\",\"packageAmount\":800000,\"minSemester\":1,\"applyBy\":\"$(date -d '+30 days' +%F)\",\"dream\":false,\"programIds\":[$PROG],\"rounds\":[\"Interview\"]}"; DRV=$(id); DRVNO=$(jq -r .driveNo <<<"$BODY")
call ${STOK[0]} POST /placement/drives/$DRV/apply; A1=$(id); call ${STOK[1]} POST /placement/drives/$DRV/apply; A2=$(id)
call $TPO POST /placement/applications/$A1/advance; call $TPO POST /placement/applications/$A1/offer; call ${STOK[0]} POST /placement/applications/$A1/accept
call $TPO POST /placement/applications/$A2/reject '{"note":"Not selected"}'
call ${STOK[1]} POST /placement/internships "{\"organisation\":\"Accreditation Labs\",\"title\":\"Intern\",\"startsOn\":\"$TODAY\",\"endsOn\":\"$(date -d '+60 days' +%F)\",\"mentorId\":$FACID}"; IN=$(id)
call $FAC POST /placement/internships/$IN/complete '{"grade":"A"}'; check "setup: internship completed" "$(jq -r .status <<<"$BODY")" "COMPLETED"
# research: one sanctioned project and one verified paper in the department
call $FAC POST /research/projects "{\"title\":\"Low-power radios\",\"fundingAgency\":\"Synthetic Board\",\"startsOn\":\"$TODAY\",\"endsOn\":\"2029-12-31\",\"budget\":[{\"head\":\"EQUIPMENT\",\"amount\":300000}],\"members\":[]}"; RP=$(id); RPNO=$(jq -r .projectNo <<<"$BODY")
call $FAC POST /research/projects/$RP/submit; call $RO POST /research/projects/$RP/review '{"decision":"APPROVED","sanctioned":[{"head":"EQUIPMENT","amount":250000}]}'
check "setup: project sanctioned" "$(jq -r .sanctioned <<<"$BODY")" "250000.00"
call $FAC POST /research/outputs "{\"kind\":\"JOURNAL\",\"title\":\"Radios\",\"venue\":\"Synthetic Journal\",\"year\":$YEAR,\"identifier\":\"10.5555/acc.$RUN\",\"indexing\":\"SCOPUS\"}"; OUT=$(id)
call $RO POST /research/outputs/$OUT/verify '{"accept":true}'

echo "== M18 Cycle and metrics"
call $IQ POST /accreditation/cycles "{\"framework\":\"NBA\",\"title\":\"NBA Electronics $RUN\",\"academicYearId\":$AY,\"departmentId\":$DEPT,\"periodFrom\":\"$FROM\",\"periodTo\":\"$TO\"}"; CY=$(id)
check "the IQAC opens an NBA cycle for the department" "$CODE $(jq -r '"\(.cycleNo|test("^AC-")) \(.status)"' <<<"$BODY")" "200 true OPEN"
call $HOD POST /accreditation/cycles "{\"framework\":\"NBA\",\"title\":\"x\",\"academicYearId\":$AY,\"periodFrom\":\"$FROM\",\"periodTo\":\"$TO\"}"; check "only the IQAC opens cycles" "$CODE" "403"
call $IQ POST /accreditation/cycles "{\"framework\":\"NAAC\",\"title\":\"x\",\"academicYearId\":$AY,\"periodFrom\":\"$TO\",\"periodTo\":\"$FROM\"}"; check "the period must run forwards" "$CODE" "409"
metric() { call $IQ POST /accreditation/cycles/$CY/metrics "{\"code\":\"$1\",\"title\":\"$2\",\"source\":\"$3\",\"unit\":\"$4\",\"ownerId\":$5}"; id; }
M1=$(metric 2.6.3 "Pass percentage of students" PASS_PERCENTAGE "" $HODID); call $HOD GET /accreditation/metrics/$M1; check "a computed metric gets its unit and starts pending" "$(jq -r '"\(.unit) \(.status)"' <<<"$BODY")" "% PENDING"
M2=$(metric 5.2.1 "Placement percentage" PLACEMENT_PERCENTAGE "" $HODID)
M3=$(metric 1.3.4 "Students completing internships" INTERNSHIPS_COMPLETED "" $HODID)
M4=$(metric 3.1.1 "Research grants received" RESEARCH_GRANTS "" $FACID)
M5=$(metric 3.4.3 "Verified publications" VERIFIED_PUBLICATIONS "" $FACID)
M6=$(metric 4.1.3 "Classrooms with ICT facilities" MANUAL "rooms" $IQID)
metric 2.6.3 "Duplicate" MANUAL "" $HODID >/dev/null; check "metric codes are unique in a cycle" "$CODE" "409"
metric 9.9 "Student owner" MANUAL "" ${SIDS[0]} >/dev/null; check "a student cannot own a metric" "$CODE" "409"

echo "== M18 Computing from approved records"
call $FAC POST /accreditation/metrics/$M1/compute; check "only the owner or the IQAC computes" "$CODE" "403"
call $HOD POST /accreditation/metrics/$M1/compute
check "pass percentage 75.00 from 4 current results" "$(jq -r '"\(.value) \(.trace.results) \(.trace.passed)"' <<<"$BODY")" "75.00 4 3"
check "the trace names the exam, its release and the 4 approved marks" "$(jq -r '"\(.trace.exams[0].exam) \(.trace.exams[0].releases|join(",")) \(.trace.approvedMarks)"' <<<"$BODY")" "AE$RUN 1 4"
call $HOD POST /accreditation/metrics/$M2/compute; check "placement percentage 50.00, traced to the drive" "$(jq -r '"\(.value) \(.trace.drives[0].drive)"' <<<"$BODY")" "50.00 $DRVNO"
call $HOD POST /accreditation/metrics/$M3/compute; check "1 internship completed" "$(jq -r '"\(.value) \(.trace.internships|length)"' <<<"$BODY")" "1.00 1"
call $FAC POST /accreditation/metrics/$M4/compute; check "grants 250000 traced to the project" "$(jq -r '"\(.value) \(.trace.projects[0].projectNo)"' <<<"$BODY")" "250000.00 $RPNO"
call $FAC POST /accreditation/metrics/$M5/compute; check "1 verified Scopus journal paper with its DOI" "$(jq -r '"\(.value) \(.trace.byKind.JOURNAL) \(.trace.identifiers[0])"' <<<"$BODY")" "1.00 1 10.5555/acc.$RUN"
call $IQ PUT /accreditation/metrics/$M6/value '{"value":24,"note":"Room audit"}'; check "the owner enters a manual value" "$(jq -r .value <<<"$BODY")" "24.00"
call $IQ PUT /accreditation/metrics/$M1/value '{"value":99}'; check "a computed metric cannot be typed in" "$CODE" "403"
call $HOD PUT /accreditation/metrics/$M1/value '{"value":99}'; check "even by its owner" "$CODE" "409"
call $IQ POST /accreditation/metrics/$M6/compute; check "a manual metric is not computed" "$CODE" "409"
call $IQ POST /accreditation/cycles "{\"framework\":\"NAAC\",\"title\":\"Empty year $RUN\",\"academicYearId\":$AY2,\"departmentId\":$DEPT,\"periodFrom\":\"$FROM\",\"periodTo\":\"$TO\"}"; CY2=$(id)
call $IQ POST /accreditation/cycles/$CY2/metrics "{\"code\":\"2.6.3\",\"title\":\"Pass\",\"source\":\"PASS_PERCENTAGE\",\"ownerId\":$HODID}"; MX=$(id)
call $HOD POST /accreditation/metrics/$MX/compute; check "no published results for a year means no value" "$CODE $(jq -r '.detail|test("no published results")' <<<"$BODY")" "409 true"

echo "== M18 Evidence, submission and IQAC approval"
call $IQ POST /accreditation/metrics/$M6/submit; check "a manual value needs evidence" "$CODE" "409"
call $IQ POST /accreditation/metrics/$M6/evidence '{"title":"ICT room audit","reference":"docs/iqac/ict-audit-2026.pdf"}'; check "evidence is attached" "$(jq -r .evidenceCount <<<"$BODY")" "1"
call $IQ POST /accreditation/metrics/$M6/submit; check "the manual metric is submitted" "$(jq -r .status <<<"$BODY")" "SUBMITTED"
call $IQ POST /accreditation/metrics/$M6/review '{"approve":true}'; check "the IQAC cannot approve a metric it owns" "$CODE" "403"
call $IQ2 POST /accreditation/metrics/$M6/review '{"approve":true}'; check "another IQAC member approves it" "$(jq -r .status <<<"$BODY")" "APPROVED"
call $IQ POST /accreditation/metrics/$M6/evidence '{"title":"late","reference":"x"}'; check "an approved metric is frozen" "$CODE" "409"
call $HOD POST /accreditation/metrics/$M1/submit; call $IQ POST /accreditation/metrics/$M1/review '{"approve":false}'; check "returning needs a comment" "$CODE" "409"
call $IQ POST /accreditation/metrics/$M1/review '{"approve":false,"comment":"Include the supplementary exam"}'; check "the IQAC returns the metric" "$(jq -r .status <<<"$BODY")" "RETURNED"
call $HOD POST /accreditation/metrics/$M1/compute; call $HOD POST /accreditation/metrics/$M1/submit; call $IQ POST /accreditation/metrics/$M1/review '{"approve":true}'
check "recomputed, resubmitted and approved, with the full history" "$(jq -r '[.history[].event]|join(",")' <<<"$BODY")" "ADDED,COMPUTED,SUBMITTED,RETURNED,COMPUTED,SUBMITTED,APPROVED"
call $IQ POST /accreditation/cycles/$CY/submit; check "a cycle with unapproved metrics cannot be submitted" "$CODE $(jq -r '.detail|test("4 of 6")' <<<"$BODY")" "409 true"
for m in $M2 $M3; do call $HOD POST /accreditation/metrics/$m/submit; call $IQ POST /accreditation/metrics/$m/review '{"approve":true}'; done
for m in $M4 $M5; do call $FAC POST /accreditation/metrics/$m/submit; call $IQ POST /accreditation/metrics/$m/review '{"approve":true}'; done
call $IQ POST /accreditation/cycles/$CY/submit; check "with every metric approved the cycle is submitted" "$(jq -r '"\(.status) \(.approvedCount)/\(.metricCount)"' <<<"$BODY")" "SUBMITTED 6/6"
call $IQ POST /accreditation/cycles/$CY/metrics "{\"code\":\"7.1\",\"title\":\"late\",\"source\":\"MANUAL\",\"ownerId\":$HODID}"; check "a submitted cycle takes no new metrics" "$CODE" "409"

echo "== M18 Report and access"
call $IQ GET /accreditation/cycles/$CY/report
check "the report carries values, evidence and traces" "$(jq -r '[.metrics[]|select(.code=="2.6.3" or .code=="4.1.3")|"\(.code)=\(.value)/\(.evidence|length)/\(.trace!=null)"]|join(" ")' <<<"$BODY")" "2.6.3=75.00/0/true 4.1.3=24.00/1/false"
call $HOD GET /accreditation/metrics/mine; check "the HOD sees the 3 metrics they own in this cycle" "$(jq "[.[]|select(.cycleId==$CY)]|length" <<<"$BODY")" "3"
call $HOD GET /accreditation/metrics/$M4; check "owners cannot open others' metrics" "$CODE" "403"
call $HOD GET /accreditation/cycles/$CY/report; check "only the IQAC, deans and auditors read the report" "$CODE" "403"
call ${STOK[0]} GET /accreditation/metrics/mine; check "a student owns no metrics" "$(jq length <<<"$BODY")" "0"

echo
echo "Result: $PASS passed, $FAIL failed"
[[ $FAIL -eq 0 ]]
