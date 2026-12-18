#!/usr/bin/env bash
# TKT-0002 checks: bad requests return a reason. Usage: API=http://localhost:8081/api scripts/tkt-0002-checks.sh
set -uo pipefail
API=${API:-http://localhost:8080/api}; PASS=0; FAIL=0
T=$(curl -s "$API/auth/login" -H 'content-type: application/json' -d '{"username":"admin","password":"Admin@123"}' | jq -r .accessToken)
chk() { local d=$1 code=$2 body=$3 want=$4
  if [[ $code == 400 && $(jq -r '.detail // ""' <<<"$body") == *"$want"* ]]; then echo "ok   $d"; PASS=$((PASS+1)); else echo "FAIL $d ($code $body)"; FAIL=$((FAIL+1)); fi; }
req() { curl -s -o /tmp/tk.b -w '%{http_code}' -H "Authorization: Bearer $T" -H 'content-type: application/json' "$@"; }
c=$(req "$API/results");             chk "missing examId names the parameter" "$c" "$(cat /tmp/tk.b)" "examId"
c=$(req "$API/results/abc/trace");   chk "wrong type names the parameter"     "$c" "$(cat /tmp/tk.b)" "'id' must be Long"
c=$(req -X POST -d '{bad' "$API/exams"); chk "malformed JSON gives a reason"   "$c" "$(cat /tmp/tk.b)" "not valid JSON"
echo "Result: $PASS passed, $FAIL failed"; [[ $FAIL == 0 ]]
