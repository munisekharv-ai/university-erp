#!/usr/bin/env bash
# Phase 2 wave 4 (M17): verify research proposals reviewed before they start, grant spending held within each sanctioned
# budget head, and publications and patents verified before they count in reporting.
# Synthetic data only.   API=http://localhost:8080/api ./scripts/wave4-research.sh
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
TODAY=$(date +%F); YEAR=$(date +%Y)

echo "== Setup (run $RUN)"
ADMIN=$(login admin "$ADMIN_PASSWORD"); [[ "$ADMIN" != null && -n "$ADMIN" ]] || { echo "admin login failed"; exit 1; }
call $ADMIN POST /master/campuses "{\"code\":\"RC$RUN\",\"name\":\"Research Campus\"}"; CAMPUS=$(id)
call $ADMIN POST /master/schools "{\"code\":\"RS$RUN\",\"name\":\"School of Sciences\",\"campus\":{\"id\":$CAMPUS}}"; SCHOOL=$(id)
call $ADMIN POST /master/departments "{\"code\":\"RD$RUN\",\"name\":\"Chemistry $RUN\",\"school\":{\"id\":$SCHOOL}}"; DEPT=$(id)
[[ "$DEPT" =~ ^[0-9]+$ ]] || { echo "setup failed: $BODY"; exit 1; }
mkuser() { call $ADMIN POST /admin/users "{\"username\":\"$1\",\"password\":\"Rs@123456\",\"fullName\":\"$2\",\"userType\":\"$3\",\"uniqueId\":\"RU$RUN-$1\",\"departmentId\":$DEPT,\"roles\":[\"$4\"],\"mustChangePassword\":false}"; id; }
PI=$(mkuser pi$RUN "Dr Anita Desai" FACULTY FACULTY); COPI=$(mkuser cp$RUN "Dr Vikram Sen" FACULTY FACULTY); OUT=$(mkuser ot$RUN "Dr Leela Nair" FACULTY FACULTY)
ROID=$(mkuser ro$RUN "Research Dean" STAFF RESEARCH); STAFFID=$(mkuser sx$RUN "Lab Assistant" STAFF PLACEMENT)
PIT=$(login pi$RUN Rs@123456); CPT=$(login cp$RUN Rs@123456); OTT=$(login ot$RUN Rs@123456); RO=$(login ro$RUN Rs@123456); SXT=$(login sx$RUN Rs@123456)
budget='[{"head":"EQUIPMENT","amount":500000},{"head":"CONSUMABLES","amount":150000},{"head":"TRAVEL","amount":50000}]'
proj() { echo "{\"title\":\"$1\",\"abstractText\":\"Synthetic proposal\",\"fundingAgency\":\"Synthetic Science Board\",\"startsOn\":\"$2\",\"endsOn\":\"$3\",\"budget\":$4,\"members\":$5}"; }

echo "== M17 Proposals"
call $PIT POST /research/projects "$(proj "Green catalysts" $TODAY 2028-12-31 "$budget" "[{\"userId\":$STAFFID,\"role\":\"CO_PI\"}]")"; check "a co-investigator must be faculty" "$CODE" "409"
call $PIT POST /research/projects "$(proj "Green catalysts" $TODAY 2026-01-01 "$budget" "[]")"; check "a project must end after it starts" "$CODE" "409"
call $PIT POST /research/projects "$(proj "Green catalysts" $TODAY 2028-12-31 '[{"head":"TRAVEL","amount":1},{"head":"TRAVEL","amount":2}]' "[]")"; check "a budget head appears once" "$CODE" "409"
call $SXT POST /research/projects "$(proj "Not faculty" $TODAY 2028-12-31 "$budget" "[]")"; check "only faculty propose projects" "$CODE" "403"
call $PIT POST /research/projects "$(proj "Green catalysts" $TODAY 2028-12-31 "$budget" "[{\"userId\":$COPI,\"role\":\"CO_PI\"}]")"; P1=$(id)
check "the PI drafts a proposal with a co-PI, requesting 700000" "$CODE $(jq -r '"\(.status) \(.projectNo|test("^RP-")) \(.requested) \(.members|length)"' <<<"$BODY")" "200 DRAFT true 700000.00 1"
call $CPT POST /research/projects/$P1/submit; check "only the PI submits" "$CODE" "403"
call $OTT GET /research/projects/$P1; check "faculty not on the project cannot open it" "$CODE" "403"
call $CPT GET /research/projects/$P1; check "the co-PI can open it" "$CODE" "200"
call $RO POST /research/projects/$P1/review '{"decision":"APPROVED","sanctioned":[]}'; check "a draft cannot be reviewed" "$CODE" "409"
call $RO POST /research/projects/$P1/expenses "{\"head\":\"TRAVEL\",\"amount\":10,\"spentOn\":\"$TODAY\",\"description\":\"x\"}"; check "the research office does not record spending" "$CODE" "403"
call $PIT POST /research/projects/$P1/submit; check "the PI submits" "$(jq -r .status <<<"$BODY")" "SUBMITTED"
call $PIT PUT /research/projects/$P1 "$(proj "Changed" $TODAY 2028-12-31 "$budget" "[]")"; check "a submitted proposal cannot be edited" "$CODE" "409"
call $PIT POST /research/projects/$P1/review '{"decision":"APPROVED"}'; check "faculty cannot review" "$CODE" "403"
call $RO POST /research/projects/$P1/review '{"decision":"REVISION"}'; check "sending back needs comments" "$CODE" "409"
call $RO POST /research/projects/$P1/review '{"decision":"REVISION","comments":"Justify the equipment cost"}'; check "the committee asks for revision" "$(jq -r .status <<<"$BODY")" "REVISION"
budget2='[{"head":"EQUIPMENT","amount":450000},{"head":"CONSUMABLES","amount":150000},{"head":"TRAVEL","amount":50000}]'
call $PIT PUT /research/projects/$P1 "$(proj "Green catalysts for water treatment" $TODAY 2028-12-31 "$budget2" "[{\"userId\":$COPI,\"role\":\"CO_PI\"}]")"; check "the PI revises the budget to 650000" "$(jq -r .requested <<<"$BODY")" "650000.00"
call $PIT POST /research/projects/$P1/submit
call $RO POST /research/projects/$P1/review '{"decision":"APPROVED","sanctioned":[{"head":"EQUIPMENT","amount":400000},{"head":"CONSUMABLES","amount":150000}]}'; check "every requested head must be sanctioned" "$CODE" "409"
call $RO POST /research/projects/$P1/review '{"decision":"APPROVED","sanctioned":[{"head":"EQUIPMENT","amount":500000},{"head":"CONSUMABLES","amount":150000},{"head":"TRAVEL","amount":50000}]}'; check "no head above what was requested" "$CODE" "409"
call $RO POST /research/projects/$P1/review '{"decision":"APPROVED","comments":"Sanctioned with a cut","sanctioned":[{"head":"EQUIPMENT","amount":400000},{"head":"CONSUMABLES","amount":150000},{"head":"TRAVEL","amount":30000}]}'
check "the committee approves 580000" "$(jq -r '"\(.status) \(.sanctioned)"' <<<"$BODY")" "APPROVED 580000.00"
check "the review log keeps every decision" "$(jq -r '.reviews|map(.decision)|join(",")' <<<"$BODY")" "SUBMITTED,REVISION,SUBMITTED,APPROVED"
call $RO POST /research/projects/$P1/review '{"decision":"REJECTED","comments":"x"}'; check "an approved project cannot be reviewed again" "$CODE" "409"
call $PIT POST /research/projects "$(proj "Self review" $TODAY 2028-12-31 '[{"head":"TRAVEL","amount":1000}]' "[]")"; P2=$(id); call $PIT POST /research/projects/$P2/submit
call $RO POST /research/projects/$P2/review '{"decision":"REJECTED","comments":"Out of scope for the scheme"}'; check "the committee can reject a proposal" "$(jq -r .status <<<"$BODY")" "REJECTED"

echo "== M17 Grant spending"
spend() { call $1 POST /research/projects/$P1/expenses "{\"head\":\"$2\",\"amount\":$3,\"spentOn\":\"$4\",\"description\":\"$5\"}"; }
spend $PIT EQUIPMENT 250000 $TODAY "Spectrometer"; check "the PI records equipment spending" "$(jq -r '.budget[]|select(.head=="EQUIPMENT")|"\(.spent) \(.balance)"' <<<"$BODY")" "250000.00 150000.00"
spend $CPT EQUIPMENT 150000 $TODAY "Fume hood"; check "the co-PI can record spending to the full sanction" "$(jq -r '.budget[]|select(.head=="EQUIPMENT")|.balance' <<<"$BODY")" "0.00"
spend $PIT EQUIPMENT 1 $TODAY "One more"; check "spending past a head's sanction is refused" "$CODE $(jq -r '.detail|test("left of its sanction")' <<<"$BODY")" "409 true"
spend $PIT MANPOWER 100 $TODAY "Not a head"; check "spending needs a sanctioned head" "$CODE" "409"
spend $PIT TRAVEL 1000 2020-01-01 "Old trip"; check "spending must fall within the project dates" "$CODE" "409"
spend $OTT TRAVEL 1000 $TODAY "Not mine"; check "faculty not on the project cannot spend" "$CODE" "403"
spend $PIT TRAVEL 12000 $TODAY "Conference travel"; check "travel spending recorded, total spent 412000" "$(jq -r '"\(.spent) \(.expenses|length)"' <<<"$BODY")" "412000.00 3"
call $RO POST /research/projects/$P1/close '{"comments":"Final report received"}'; check "the research office closes the project" "$(jq -r .status <<<"$BODY")" "CLOSED"
spend $PIT TRAVEL 1000 $TODAY "After close"; check "a closed project takes no spending" "$CODE" "409"

echo "== M17 Publications and patents"
outp() { call $1 POST /research/outputs "{\"kind\":\"$2\",\"title\":\"$3\",\"venue\":\"$4\",\"year\":$5,\"identifier\":$6,\"indexing\":\"$7\"${8:+,\"projectId\":$8}}"; }
outp $PIT JOURNAL "Catalysts for clean water" "Synthetic Journal of Chemistry" $YEAR "\"10.5555/syn.$RUN.1\"" SCOPUS $P1; O1=$(id); check "the PI claims a Scopus journal paper credited to the project" "$CODE $(jq -r '"\(.status) \(.projectNo|test("^RP-"))"' <<<"$BODY")" "200 CLAIMED true"
outp $CPT JOURNAL "Same paper" "Synthetic Journal of Chemistry" $YEAR "\"10.5555/SYN.$RUN.1\"" SCOPUS; check "a DOI can be claimed only once" "$CODE" "409"
outp $OTT CONFERENCE "Not on project" "Synthetic Conf" $YEAR "\"10.5555/syn.$RUN.2\"" NONE $P1; check "a project can be credited only by its members" "$CODE" "409"
outp $PIT JOURNAL "Future paper" "Journal" $((YEAR+1)) "\"10.5555/syn.$RUN.3\"" NONE; check "the year cannot be in the future" "$CODE" "409"
outp $PIT CONFERENCE "No DOI" "Conference" $YEAR null NONE; check "a conference paper needs a DOI" "$CODE" "409"
outp $PIT PATENT "Water filter membrane" "Synthetic Patent Office" $YEAR "\"PAT-$RUN\"" SCOPUS $P1; O2=$(id); check "a patent is claimed, with no journal indexing" "$CODE $(jq -r .indexing <<<"$BODY")" "200 NONE"
outp $OTT CONFERENCE "Claimed result" "Synthetic Conf" $YEAR "\"10.5555/syn.$RUN.4\"" NONE; O3=$(id)
call $PIT POST /research/outputs/$O1/verify '{"accept":true}'; check "authors cannot verify their own claims" "$CODE" "403"
call $RO POST /research/outputs/$O1/verify '{"accept":true}'; check "the research office verifies the paper" "$(jq -r '"\(.status) \(.verifiedBy)"' <<<"$BODY")" "VERIFIED ro$RUN"
call $RO POST /research/outputs/$O1/verify '{"accept":false,"note":"x"}'; check "a verified output is not reviewed again" "$CODE" "409"
call $RO POST /research/outputs/$O2/verify '{"accept":true}'
call $RO POST /research/outputs/$O3/verify '{"accept":false}'; check "rejecting needs a reason" "$CODE" "409"
call $RO POST /research/outputs/$O3/verify '{"accept":false,"note":"DOI does not resolve"}'; check "the office rejects an unsupported claim" "$(jq -r .status <<<"$BODY")" "REJECTED"
outp $OTT CONFERENCE "Claimed again" "Synthetic Conf" $YEAR "\"10.5555/syn.$RUN.4\"" NONE; check "a rejected identifier can be claimed again with evidence" "$CODE" "200"
call $OTT GET /research/outputs; check "faculty see only their own outputs" "$(jq -r 'map(.authorName)|unique|join(",")' <<<"$BODY")" "Dr Leela Nair"

echo "== M17 Reporting and access"
call $PIT GET /research/projects; check "the PI sees their 2 projects" "$(jq length <<<"$BODY")" "2"
call $CPT GET /research/projects; check "the co-PI sees the 1 project they are on" "$(jq length <<<"$BODY")" "1"
call $RO GET /research/report
check "report: the department has 1 funded project, 580000 sanctioned, 2 verified outputs" "$(jq -r ".byDepartment[]|select(.department==\"Chemistry $RUN\")|\"\(.fundedProjects) \(.sanctioned) \(.verifiedOutputs)\"" <<<"$BODY")" "1 580000.00 2"
check "report: verified outputs include a Scopus journal paper and a patent" "$(jq -r '[.verifiedOutputs[]|select((.kind=="JOURNAL" and .indexing=="SCOPUS") or .kind=="PATENT")]|length' <<<"$BODY")" "2"
call $PIT GET /research/report; check "faculty cannot read the institution report" "$CODE" "403"

echo
echo "Result: $PASS passed, $FAIL failed"
[[ $FAIL -eq 0 ]]
