#!/usr/bin/env bash
# Phase 2 wave 3 (M12): verify procurement, stock and the asset register. Synthetic data only.
#   API=http://localhost:8080/api ./scripts/wave3-procurement.sh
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
call $ADMIN POST /master/campuses "{\"code\":\"PC$RUN\",\"name\":\"Stores Campus\"}"; CAMPUS=$(id)
call $ADMIN POST /master/schools "{\"code\":\"PS$RUN\",\"name\":\"School of Science\",\"campus\":{\"id\":$CAMPUS}}"; SCHOOL=$(id)
call $ADMIN POST /master/departments "{\"code\":\"PH$RUN\",\"name\":\"Physics\",\"school\":{\"id\":$SCHOOL}}"; PHY=$(id)
call $ADMIN POST /master/departments "{\"code\":\"CH$RUN\",\"name\":\"Chemistry\",\"school\":{\"id\":$SCHOOL}}"; CHE=$(id)
[[ "$PHY" =~ ^[0-9]+$ && "$CHE" =~ ^[0-9]+$ ]] || { echo "setup failed: $BODY"; exit 1; }
mkuser() { call $ADMIN POST /admin/users "{\"username\":\"$1\",\"password\":\"Pr@123456\",\"fullName\":\"$2\",\"userType\":\"$3\",\"uniqueId\":\"PU$RUN-$1\",\"departmentId\":$5,\"roles\":[\"$4\"],\"mustChangePassword\":false}"; id; }
SU=$(mkuser so$RUN "Stores Officer" STAFF STORES $PHY)
HU=$(mkuser hp$RUN "Dr Physics HOD" FACULTY HOD $PHY)
FU=$(mkuser fp$RUN "Dr Lab Faculty" FACULTY FACULTY $PHY)
CU=$(mkuser hc$RUN "Dr Chemistry HOD" FACULTY HOD $CHE)
XU=$(mkuser sp$RUN "A Student" STUDENT STUDENT $PHY)
SO=$(login so$RUN Pr@123456); HOD=$(login hp$RUN Pr@123456); FAC=$(login fp$RUN Pr@123456); CHOD=$(login hc$RUN Pr@123456); STU=$(login sp$RUN Pr@123456)

echo "== M12 Vendors and items"
call $SO POST /procurement/vendors "{\"code\":\"V$RUN\",\"name\":\"Synthetic Lab Supplies\",\"gstin\":\"29ABCDE1234F1Z5\"}"; VEN=$(id)
check "stores officer adds a vendor" "$CODE" "200"
call $SO POST /procurement/vendors "{\"code\":\"v$RUN\",\"name\":\"Duplicate\"}"; check "vendor codes are unique" "$CODE" "409"
call $FAC POST /procurement/vendors "{\"code\":\"W$RUN\",\"name\":\"Not allowed\"}"; check "faculty cannot add vendors" "$CODE" "403"
call $SO POST /procurement/items "{\"code\":\"OSC$RUN\",\"name\":\"Digital oscilloscope\",\"unit\":\"each\",\"kind\":\"ASSET\"}"; OSC=$(id)
call $SO POST /procurement/items "{\"code\":\"GLV$RUN\",\"name\":\"Nitrile gloves\",\"unit\":\"box\",\"kind\":\"CONSUMABLE\"}"; GLV=$(id)
call $SO POST /procurement/items "{\"code\":\"PRJ$RUN\",\"name\":\"Projector\",\"unit\":\"each\",\"kind\":\"ASSET\"}"; PRJ=$(id)
check "items added (asset and consumable)" "$(jq -r .kind <<<"$BODY")" "ASSET"

echo "== M12 Purchase requests and approval"
req() { call $1 POST /procurement/requests "{\"purpose\":\"$2\",\"lines\":[{\"itemId\":$OSC,\"quantity\":3,\"estimatedUnitCost\":42000},{\"itemId\":$GLV,\"quantity\":20,\"estimatedUnitCost\":350}]}"; }
req $FAC "Teaching lab refresh"; PR=$(id)
check "faculty raises a request for their department" "$CODE $(jq -r '.status+" "+(.requestNo|test("^PR-")|tostring)' <<<"$BODY")" "200 SUBMITTED true"
check "request total is estimated" "$(jq -r '.estimatedTotal' <<<"$BODY")" "133000.00"
check "request belongs to the requester's department" "$(jq -r .departmentId <<<"$BODY")" "$PHY"
call $STU POST /procurement/requests "{\"purpose\":\"x\",\"lines\":[{\"itemId\":$GLV,\"quantity\":1,\"estimatedUnitCost\":1}]}"; check "students cannot raise requests" "$CODE" "403"
call $FAC POST /procurement/requests "{\"purpose\":\"dup\",\"lines\":[{\"itemId\":$GLV,\"quantity\":1,\"estimatedUnitCost\":1},{\"itemId\":$GLV,\"quantity\":2,\"estimatedUnitCost\":1}]}"
check "an item can appear only once on a request" "$CODE" "409"
call $SO POST /procurement/orders "{\"requestId\":$PR,\"vendorId\":$VEN,\"lines\":[{\"itemId\":$OSC,\"quantity\":1,\"unitPrice\":40000}]}"
check "a request cannot be ordered before approval" "$CODE" "409"
call $FAC POST /procurement/requests/$PR/approve '{}'; check "faculty (not HOD) cannot approve" "$CODE" "403"
call $CHOD POST /procurement/requests/$PR/approve '{}'; check "another department's HOD cannot approve" "$CODE" "403"
call $CHOD GET /procurement/requests; check "another department's HOD does not see the request" "$(jq "map(select(.id==$PR))|length" <<<"$BODY")" "0"
req $HOD "HOD's own request"; OWN=$(id)
call $HOD POST /procurement/requests/$OWN/approve '{}'; check "an HOD cannot approve their own request" "$CODE" "409"
call $HOD POST /procurement/requests/$OWN/reject '{"note":"x"}'; check "nor reject it" "$CODE" "409"
call $HOD GET /procurement/requests; check "the HOD sees both department requests" "$(jq "map(select(.id==$PR or .id==$OWN))|length" <<<"$BODY")" "2"
call $FAC GET /procurement/requests; check "faculty see only their own requests" "$(jq "map(select(.id==$OWN))|length" <<<"$BODY")" "0"
call $HOD POST /procurement/requests/$PR/approve '{"note":"Budget head LAB-26"}'
check "the department HOD approves" "$CODE $(jq -r '.status+" "+.decidedBy' <<<"$BODY")" "200 APPROVED hp$RUN"
call $HOD POST /procurement/requests/$PR/reject '{"note":"changed mind"}'; check "a decided request cannot be decided again" "$CODE" "409"
req $FAC "Second request"; R2=$(id); call $HOD POST /procurement/requests/$R2/reject '{"note":"Not in this budget"}'
check "an HOD rejects with a reason" "$(jq -r '.status+" "+.decisionNote' <<<"$BODY")" "REJECTED Not in this budget"
call $SO POST /procurement/orders "{\"requestId\":$R2,\"vendorId\":$VEN,\"lines\":[{\"itemId\":$GLV,\"quantity\":1,\"unitPrice\":300}]}"
check "a rejected request cannot be ordered" "$CODE" "409"

echo "== M12 Purchase order"
call $SO POST /procurement/orders "{\"requestId\":$PR,\"vendorId\":$VEN,\"lines\":[{\"itemId\":$OSC,\"quantity\":4,\"unitPrice\":40000}]}"
check "an order cannot exceed the approved quantity" "$CODE $(jq -r '.detail|test("approved 3")' <<<"$BODY")" "409 true"
call $SO POST /procurement/orders "{\"requestId\":$PR,\"vendorId\":$VEN,\"lines\":[{\"itemId\":$PRJ,\"quantity\":1,\"unitPrice\":40000}]}"
check "an order cannot add items that were not requested" "$CODE" "409"
call $FAC POST /procurement/orders "{\"requestId\":$PR,\"vendorId\":$VEN,\"lines\":[{\"itemId\":$OSC,\"quantity\":3,\"unitPrice\":40000}]}"
check "faculty cannot place orders" "$CODE" "403"
call $SO POST /procurement/orders "{\"requestId\":$PR,\"vendorId\":$VEN,\"lines\":[{\"itemId\":$OSC,\"quantity\":3,\"unitPrice\":40500},{\"itemId\":$GLV,\"quantity\":20,\"unitPrice\":320}]}"; PO=$(id)
check "stores places the order" "$CODE $(jq -r '.status+" "+(.total|tostring)+" "+(.poNo|test("^PO-")|tostring)' <<<"$BODY")" "200 ISSUED 127900.00 true"
call $SO GET /procurement/requests/$PR; check "the request is now ORDERED" "$(jq -r .status <<<"$BODY")" "ORDERED"
call $SO POST /procurement/orders "{\"requestId\":$PR,\"vendorId\":$VEN,\"lines\":[{\"itemId\":$GLV,\"quantity\":1,\"unitPrice\":320}]}"
check "one order per request" "$CODE" "409"

echo "== M12 Goods receipt, stock and asset tags"
call $SO POST /procurement/orders/$PO/receipts "{\"receivedOn\":\"2026-12-23\",\"lines\":[{\"itemId\":$OSC,\"quantity\":2},{\"itemId\":$GLV,\"quantity\":15}]}"
check "first receipt creates a GRN" "$CODE $(jq -r '(.grnNo|test("^GRN-"))' <<<"$BODY")" "200 true"
check "two oscilloscopes get two asset tags" "$(jq -r '.assetTags|length' <<<"$BODY")" "2"
check "the order is partly received" "$(jq -r .order.status <<<"$BODY")" "PARTLY_RECEIVED"
TAG1=$(jq -r '.assetTags[0]' <<<"$BODY")
call $SO GET /procurement/items; check "15 boxes of gloves are in stock" "$(jq -r "map(select(.id==$GLV))[0].inStock" <<<"$BODY")" "15"
call $SO POST /procurement/orders/$PO/receipts "{\"receivedOn\":\"2026-12-24\",\"lines\":[{\"itemId\":$OSC,\"quantity\":2}]}"
check "cannot receive more than is still due" "$CODE $(jq -r '.detail|test("Only 1")' <<<"$BODY")" "409 true"
call $SO POST /procurement/orders/$PO/receipts "{\"receivedOn\":\"2026-12-24\",\"lines\":[{\"itemId\":$OSC,\"quantity\":1},{\"itemId\":$GLV,\"quantity\":5}]}"
check "second receipt completes the order" "$(jq -r '.order.status+" "+(.order.receipts|length|tostring)' <<<"$BODY")" "RECEIVED 2"
call $SO POST /procurement/orders/$PO/receipts "{\"receivedOn\":\"2026-12-24\",\"lines\":[{\"itemId\":$GLV,\"quantity\":1}]}"
check "a fully received order takes no more receipts" "$CODE" "409"
call $SO GET "/procurement/assets?departmentId=$PHY"; check "the asset register lists 3 oscilloscopes for Physics" "$(jq "map(select(.itemId==$OSC))|length" <<<"$BODY")" "3"
A1=$(jq -r "map(select(.tag==\"$TAG1\"))[0].id" <<<"$BODY")
check "each asset carries its unit cost" "$(jq -r "map(select(.id==$A1))[0].cost" <<<"$BODY")" "40500.00"

echo "== M12 Stock issue"
call $SO POST /procurement/items/$GLV/issue "{\"departmentId\":$CHE,\"quantity\":8,\"note\":\"Chemistry lab week 1\"}"
check "stores issues gloves" "$CODE $(jq -r .inStock <<<"$BODY")" "200 12"
call $SO POST /procurement/items/$GLV/issue "{\"departmentId\":$CHE,\"quantity\":13,\"note\":\"too many\"}"
check "stock cannot go below zero" "$CODE $(jq -r '.detail|test("Only 12")' <<<"$BODY")" "409 true"
call $SO POST /procurement/items/$OSC/issue "{\"departmentId\":$CHE,\"quantity\":1,\"note\":\"x\"}"; check "assets are not issued from stock" "$CODE" "409"
call $SO GET /procurement/items/$GLV/movements; check "stock movements: 2 receipts and 1 issue" "$(jq -r 'map(.kind)|join(",")' <<<"$BODY")" "RECEIPT,RECEIPT,ISSUE"

echo "== M12 Asset custody, repair and disposal"
call $SO POST /procurement/assets/$A1/transfer "{\"departmentId\":$PHY,\"custodianId\":$FU,\"location\":\"Lab 2\"}"
check "asset assigned to a custodian" "$CODE $(jq -r '.custodianName+" / "+.location' <<<"$BODY")" "200 Dr Lab Faculty / Lab 2"
call $FAC GET /procurement/assets/mine; check "the custodian sees the asset they hold" "$(jq -r "map(.tag)|index(\"$TAG1\")!=null" <<<"$BODY")" "true"
call $FAC POST /procurement/assets/$A1/transfer "{\"departmentId\":$CHE}"; check "faculty cannot transfer assets" "$CODE" "403"
call $SO POST /procurement/assets/$A1/return '{"note":"not out"}'; check "cannot return an asset that is not under repair" "$CODE" "409"
call $SO POST /procurement/assets/$A1/repair '{"note":"Channel 2 noisy"}'; check "asset sent for repair" "$(jq -r .status <<<"$BODY")" "UNDER_REPAIR"
call $SO POST /procurement/assets/$A1/return '{"note":"Repaired under warranty"}'; check "asset back in use" "$(jq -r .status <<<"$BODY")" "IN_USE"
call $SO POST /procurement/assets/$A1/dispose '{"disposedOn":"2026-01-01","reason":"x"}'; check "cannot dispose before it was received" "$CODE" "409"
call $SO POST /procurement/assets/$A1/dispose '{"disposedOn":"2026-12-30","reason":"Damaged beyond repair"}'
check "asset disposed" "$(jq -r '.status+" "+(.custodianId|tostring)' <<<"$BODY")" "DISPOSED null"
check "asset history has 5 events" "$(jq -r '.history|map(.event)|join(",")' <<<"$BODY")" "RECEIVED,TRANSFERRED,REPAIR,RETURNED,DISPOSED"
call $SO POST /procurement/assets/$A1/transfer "{\"departmentId\":$PHY}"; check "a disposed asset is final" "$CODE" "409"
call $SO GET /procurement/items; check "assets in service drop to 2" "$(jq -r "map(select(.id==$OSC))[0].assetsInService" <<<"$BODY")" "2"
call $STU GET /procurement/assets; check "students cannot read the asset register" "$CODE" "403"

echo
echo "Result: $PASS passed, $FAIL failed"
[[ $FAIL -eq 0 ]]
