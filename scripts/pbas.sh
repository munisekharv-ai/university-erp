#!/usr/bin/env bash
# M22 PBAS: verify faculty appraisal per the UGC Regulations, 2018, Appendix II. Teaching is graded from classes taken
# (M06) against classes assigned (Table 1); activities come from M08 and M17 plus verified self claims; the research
# score follows Table 2, including author shares, joint projects and the 30% cap on policy documents and lectures.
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
LATER=$(date -d '+30 days' +%F)
FROM=$(date -d '-300 days' +%F); TO=$(date -d '+30 days' +%F); TODAY=$(date +%F); YEAR=$(date +%Y)

echo "== Setup (run $RUN)"
ADMIN=$(login admin "$ADMIN_PASSWORD"); [[ "$ADMIN" != null && -n "$ADMIN" ]] || { echo "admin login failed"; exit 1; }
call $ADMIN POST /master/campuses "{\"code\":\"QC$RUN\",\"name\":\"PBAS Campus\"}"; CAMPUS=$(id)
call $ADMIN POST /master/schools "{\"code\":\"QS$RUN\",\"name\":\"School of Science\",\"campus\":{\"id\":$CAMPUS}}"; SCHOOL=$(id)
dept() { call $ADMIN POST /master/departments "{\"code\":\"$1$RUN\",\"name\":\"$2 $RUN\",\"school\":{\"id\":$SCHOOL}}"; id; }
DEPT=$(dept QD Botany); DEPT2=$(dept QE Zoology)
call $ADMIN POST /master/programs "{\"code\":\"QB$RUN\",\"name\":\"B.Sc Botany\",\"level\":\"UG\",\"durationYears\":3,\"department\":{\"id\":$DEPT}}"; PROG=$(id)
call $ADMIN POST /master/regulations "{\"code\":\"QR$RUN\",\"name\":\"Regulation 2026\",\"program\":{\"id\":$PROG},\"effectiveFrom\":\"2026-01-01\"}"; REGL=$(id)
call $ADMIN POST /master/academic-years "{\"code\":\"QY$RUN\",\"startDate\":\"$(date -d '-300 days' +%F)\",\"endDate\":\"$(date -d '+60 days' +%F)\",\"current\":false}"; AY=$(id)
call $ADMIN POST /master/courses "{\"code\":\"QX$RUN\",\"title\":\"Plant Physiology\",\"credits\":4,\"courseType\":\"THEORY\",\"department\":{\"id\":$DEPT}}"; COURSE=$(id)
[[ "$PROG" =~ ^[0-9]+$ && "$AY" =~ ^[0-9]+$ && "$COURSE" =~ ^[0-9]+$ ]] || { echo "setup failed: $BODY"; exit 1; }
call $ADMIN POST /curriculum/regulations/$REGL/courses "{\"semester\":1,\"courseId\":$COURSE,\"category\":\"CORE\"}"
mkuser() { call $ADMIN POST /admin/users "{\"username\":\"$1\",\"password\":\"Pb@123456\",\"fullName\":\"$2\",\"userType\":\"$3\",\"uniqueId\":\"QU$RUN-$1\",\"departmentId\":${5:-$DEPT},\"roles\":$4,\"mustChangePassword\":false}"; id; }
F1=$(mkuser fa$RUN "Dr Nisha Kulkarni" FACULTY '["FACULTY","EVALUATOR"]'); F2=$(mkuser fb$RUN "Dr Arun Pillai" FACULTY '["FACULTY"]')
H1=$(mkuser hd$RUN "Dr Rekha Iyer" FACULTY '["HOD","FACULTY"]'); H2=$(mkuser hz$RUN "Dr Omar Khan" FACULTY '["HOD"]' $DEPT2)
mkuser iq$RUN "IQAC" STAFF '["IQAC"]' >/dev/null; mkuser rg$RUN "Registrar" STAFF '["REGISTRAR"]' >/dev/null; mkuser co$RUN "Controller" STAFF '["COE"]' >/dev/null
mkuser ro$RUN "Research Office" STAFF '["RESEARCH"]' >/dev/null; ST=$(mkuser st$RUN "Office Staff" STAFF '["PLACEMENT"]')
FA=$(login fa$RUN Pb@123456); FB=$(login fb$RUN Pb@123456); HD=$(login hd$RUN Pb@123456); HZ=$(login hz$RUN Pb@123456)
IQ=$(login iq$RUN Pb@123456); REG=$(login rg$RUN Pb@123456); COE=$(login co$RUN Pb@123456); RO=$(login ro$RUN Pb@123456); STT=$(login st$RUN Pb@123456)
call $ADMIN POST /admissions/applications "{\"fullName\":\"PBAS Student\",\"email\":\"q.$RUN@applicant.example\",\"programId\":$PROG,\"academicYearId\":$AY}"
call $ADMIN POST /admissions/applications/$(id)/admit '{"reason":"PBAS setup"}'; S1=$(jq -r .student.studentId <<<"$BODY")
# M05/M06: Dr Kulkarni teaches Mondays and takes 9 classes
call $ADMIN POST /registration/offerings "{\"courseId\":$COURSE,\"academicYearId\":$AY,\"semester\":1,\"section\":\"A\",\"capacity\":40}"; OFF=$(id)
call $ADMIN POST /registration/cohort "{\"programId\":$PROG,\"academicYearId\":$AY,\"semester\":1}"; call $ADMIN POST /registration/offerings/$OFF/publish
call $REG POST /timetable/rooms "{\"code\":\"QR$RUN\",\"name\":\"Botany lab\",\"capacity\":30}"; ROOM=$(id)
call $REG POST /timetable/slots "{\"offeringId\":$OFF,\"facultyId\":$F1,\"roomId\":$ROOM,\"dayOfWeek\":1,\"startTime\":\"09:00\",\"endTime\":\"10:00\"}"; SLOT=$(id)
MON=$(date -d "last monday" +%F)
for w in 0 1 2 3 4 5 6 7 8; do call $FA POST /attendance/slots/$SLOT "{\"date\":\"$(date -d "$MON -$((w*7)) days" +%F)\",\"entries\":[{\"studentId\":$S1,\"status\":\"PRESENT\"}]}"; done
check "setup: 9 classes recorded in M06" "$CODE" "200"
# M08: she evaluates an answer script
call $COE POST /exams "{\"code\":\"QE$RUN\",\"name\":\"Physiology\",\"courseId\":$COURSE,\"academicYearId\":$AY,\"examDate\":\"$TODAY\",\"parts\":[{\"partCode\":\"Q1\",\"maxMarks\":100}]}"; EX=$(id); PART=$(jq -r '.parts[0].id' <<<"$BODY")
call $COE POST /exams/$EX/registrations "{\"studentIds\":[$S1]}"; RG1=$(jq -r '.[0].id' <<<"$BODY")
call $COE POST /exams/$EX/scripts "{\"registrationId\":$RG1,\"barcode\":\"Q$RUN\",\"pageCount\":2}"; SC=$(id)
call $COE PUT /exams/scripts/$SC/segments "{\"segments\":[{\"questionPartId\":$PART,\"pageFrom\":1,\"pageTo\":2}]}"
call $COE POST /exams/scripts/assign "{\"scriptIds\":[$SC],\"evaluator\":\"fa$RUN\"}"
call $FA GET /exams/scripts/$SC; SEG=$(jq -r '.segments[0].id' <<<"$BODY"); call $FA PUT /exams/scripts/$SC/marks "{\"marks\":[{\"segmentId\":$SEG,\"marks\":70}]}"
call $COE POST /exams/scripts/$SC/approve '{}'; check "setup: script evaluated and approved" "$(jq -r .status <<<"$BODY")" "APPROVED"
# M17: a 15 lakh project led by Dr Kulkarni with Dr Pillai as co-PI, and a verified journal paper
call $FA POST /research/projects "{\"title\":\"Drought-tolerant millets\",\"fundingAgency\":\"Synthetic Board\",\"startsOn\":\"$TODAY\",\"endsOn\":\"2029-12-31\",\"budget\":[{\"head\":\"EQUIPMENT\",\"amount\":1500000}],\"members\":[{\"userId\":$F2,\"role\":\"CO_PI\"}]}"; RP=$(id)
call $FA POST /research/projects/$RP/submit; call $RO POST /research/projects/$RP/review '{"decision":"APPROVED","sanctioned":[{"head":"EQUIPMENT","amount":1500000}]}'
call $FA POST /research/outputs "{\"kind\":\"JOURNAL\",\"title\":\"Millet roots under drought\",\"venue\":\"Synthetic Plant Journal\",\"year\":$YEAR,\"identifier\":\"10.5555/pbas.$RUN\",\"indexing\":\"SCOPUS\"}"; OUT=$(id)
call $RO POST /research/outputs/$OUT/verify '{"accept":true}'; check "setup: project approved and paper verified" "$(jq -r .status <<<"$BODY")" "VERIFIED"

echo "== M22 Cycle and the ERP record"
call $IQ POST /pbas/cycles "{\"title\":\"PBAS $RUN\",\"periodFrom\":\"$FROM\",\"periodTo\":\"$TO\"}"; CY=$(id); check "the IQAC opens a PBAS cycle" "$CODE $(jq -r '.cycleNo|test("^PB-")' <<<"$BODY")" "200 true"
call $FA POST /pbas/cycles "{\"title\":\"x\",\"periodFrom\":\"$FROM\",\"periodTo\":\"$TO\"}"; check "faculty cannot open cycles" "$CODE" "403"
call $STT POST /pbas/cycles/$CY/appraisals; check "staff who are not teachers are not appraised" "$CODE" "403"
call $FA POST /pbas/cycles/$CY/appraisals; AP=$(id)
check "9 classes taken are read from M06" "$(jq -r .classesTaken <<<"$BODY")" "9"
check "activities b, f and g come from M08 and M17" "$(jq -r '[.activities[]|select(.source=="ERP")|.code]|join(",")' <<<"$BODY")" "b,f,g"
check "the verified paper is imported at 13 points (8 for sciences + 5 without an impact factor)" "$(jq -r '.research[]|select(.category=="PAPER")|"\(.points) \(.status)"' <<<"$BODY")" "13.00 ACCEPTED"
check "the 15 lakh joint ongoing project scores 2.5 (5, halved)" "$(jq -r '.research[]|select(.category=="PROJECT_ONGOING")|.points' <<<"$BODY")" "2.50"
PAPER=$(jq -r '.research[]|select(.category=="PAPER")|.id' <<<"$BODY")
call $FA POST /pbas/cycles/$CY/appraisals; check "one appraisal per faculty member per cycle" "$CODE" "409"
call $FB POST /pbas/cycles/$CY/appraisals; AP2=$(id); check "the co-PI is credited with the project too" "$(jq -r '[.research[].category]|join(",")' <<<"$BODY")" "PROJECT_ONGOING"

echo "== M22 Faculty claims"
call $FA PUT /pbas/research/$PAPER '{"impactFactor":2.5,"authors":3,"principalAuthor":true}'
check "impact factor 2.5, first of 3 authors: (8+20) x 70% = 19.6" "$(jq -r ".research[]|select(.id==$PAPER)|.points" <<<"$BODY")" "19.60"
call $FA PUT /pbas/research/$PAPER '{"impactFactor":2.5,"authors":3,"principalAuthor":false}'
check "as a joint author of 3 the share is 30% / 2 = 4.2" "$(jq -r ".research[]|select(.id==$PAPER)|.points" <<<"$BODY")" "4.20"
call $FA PUT /pbas/research/$PAPER '{"impactFactor":2.5,"authors":3,"principalAuthor":true}'
call $FA POST /pbas/appraisals/$AP/activities '{"code":"a","description":"Coordinator, departmental timetable","evidence":"Office order QO-12"}'
call $FA POST /pbas/appraisals/$AP/activities '{"code":"c","description":"NSS camp","evidence":"Photos only"}'
call $FA POST /pbas/appraisals/$AP/activities '{"code":"z","description":"x","evidence":"y"}'; check "activity codes are a to g" "$CODE" "400"
claim() { call $FA POST /pbas/appraisals/$AP/research "{\"category\":\"$1\",\"title\":\"$2\",\"evidence\":\"$3\"}"; jq -r ".research[]|select(.title==\"$2\")|.id" <<<"$BODY"; }
BOOK=$(claim BOOK_NATIONAL "Field Botany" "ISBN 978-0-00-000000-0"); POL=$(claim POLICY_INTERNATIONAL "FAO note on millets" "Synthetic FAO ref")
LEC=$(claim LECTURE_ABROAD "Invited talk, Synthetic University" "Invitation letter"); BAD=$(claim MPHIL_PG "Unsupported" "none")
call $FA POST /pbas/appraisals/$AP/research '{"category":"NOBEL","title":"x","evidence":"y"}'; check "only Table 2 categories are accepted" "$CODE" "409"
call $FA POST /pbas/appraisals/$AP/submit; check "classes assigned are needed first" "$CODE" "409"
call $FA PUT /pbas/appraisals/$AP/teaching '{"discipline":"SCIENCE","classesAssigned":10}'
call $FB GET /pbas/appraisals/$AP; check "colleagues cannot open an appraisal" "$CODE" "403"
call $FA POST /pbas/appraisals/$AP/submit; check "she submits" "$(jq -r .status <<<"$BODY")" "SUBMITTED"
call $FA PUT /pbas/appraisals/$AP/teaching '{"discipline":"SCIENCE","classesAssigned":9}'; check "a submitted appraisal cannot be changed" "$CODE" "409"

echo "== M22 Head of department review"
call $HD GET /pbas/cycles/$CY/queue; check "the HOD's queue has her appraisal" "$(jq "map(select(.id==$AP))|length" <<<"$BODY")" "1"
call $HZ GET /pbas/cycles/$CY/queue; check "another department's HOD does not see it" "$(jq "map(select(.id==$AP))|length" <<<"$BODY")" "0"
call $HZ POST /pbas/research/$BOOK/verdict '{"accept":true}'; check "another department's HOD cannot review" "$CODE" "403"
call $HD POST /pbas/research/$PAPER/verdict '{"accept":false,"note":"x"}'; check "ERP records are not re-reviewed" "$CODE" "409"
call $HD POST /pbas/appraisals/$AP/finalise '{}'; check "finalising waits for every self claim" "$CODE $(jq -r '.detail|test("6 self claim")' <<<"$BODY")" "409 true"
act() { jq -r ".activities[]|select(.code==\"$1\")|.id" <<<"$BODY"; }
call $HD GET /pbas/appraisals/$AP; AA=$(act a); AC=$(act c)
call $HD POST /pbas/activities/$AA/verdict '{"accept":true}'
call $HD POST /pbas/activities/$AC/verdict '{"accept":false}'; check "a rejection needs a reason" "$CODE" "409"
call $HD POST /pbas/activities/$AC/verdict '{"accept":false,"note":"No attendance certificate"}'
for i in $BOOK $POL $LEC; do call $HD POST /pbas/research/$i/verdict '{"accept":true}'; done
call $HD POST /pbas/research/$BAD/verdict '{"accept":false,"note":"No dissertation on record"}'
check "provisional score applies the 30% cap: 32.1 + 13.75 = 45.85" "$(jq -r '.score|"\(.researchScore) \(.lecturesAndPolicyCapped) \(.meetsThreeHeadings)"' <<<"$BODY")" "45.85 true true"
call $HD POST /pbas/appraisals/$AP/finalise '{"remarks":"Strong year"}'
check "teaching 90% is good, 4 activities are good, overall good" "$(jq -r '"\(.teachingPct) \(.teachingGrade) \(.activityCount) \(.activityGrade) \(.overallGrade)"' <<<"$BODY")" "90.00 GOOD 4 GOOD GOOD"
check "research score 45.85 is recorded" "$(jq -r '"\(.status) \(.researchScore)"' <<<"$BODY")" "FINALISED 45.85"
check "the log keeps every step" "$(jq -r '[.history[].event]|join(",")|test("^STARTED,SUBMITTED,ACCEPTED,REJECTED,ACCEPTED,ACCEPTED,ACCEPTED,REJECTED,FINALISED$")' <<<"$BODY")" "true"

echo "== M22 A weak year, a return and the report"
call $FB PUT /pbas/appraisals/$AP2/teaching '{"discipline":"SCIENCE","classesAssigned":10}'; call $FB POST /pbas/appraisals/$AP2/submit
call $HD POST /pbas/appraisals/$AP2/return '{}'; check "returning needs remarks" "$CODE" "409"
call $HD POST /pbas/appraisals/$AP2/return '{"remarks":"Attach your timetable"}'; check "the HOD returns it" "$(jq -r .status <<<"$BODY")" "RETURNED"
call $FB POST /pbas/appraisals/$AP2/submit; call $HD POST /pbas/appraisals/$AP2/finalise '{"remarks":"No classes recorded"}'
check "no classes taken: teaching and overall not satisfactory" "$(jq -r '"\(.teachingPct) \(.teachingGrade) \(.activityGrade) \(.overallGrade)"' <<<"$BODY")" "0.00 NOT_SATISFACTORY SATISFACTORY NOT_SATISFACTORY"
call $HD POST /pbas/cycles/$CY/appraisals; check "a head of department is appraised too" "$CODE" "200"
call $IQ GET /pbas/cycles/$CY/report
check "the report shows both finalised grades" "$(jq -r '[.byGrade[]|"\(.grade)=\(.count)"]|join(" ")' <<<"$BODY")" "GOOD=1 NOT_SATISFACTORY=1"
call $FA GET /pbas/cycles/$CY/report; check "faculty cannot read the cycle report" "$CODE" "403"
call $IQ POST /pbas/cycles/$CY/close; check "the IQAC closes the cycle" "$(jq -r .status <<<"$BODY")" "CLOSED"
call $FA GET /pbas/appraisals/mine; check "she sees her finalised appraisal" "$(jq -r ".[]|select(.id==$AP)|.overallGrade" <<<"$BODY")" "GOOD"

echo
echo "Result: $PASS passed, $FAIL failed"
[[ $FAIL -eq 0 ]]
