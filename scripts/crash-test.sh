#!/usr/bin/env bash
# Kills the judge in the middle of checking a fix, starts it again, and shows that the job is retried,
# finishes, and records exactly one verdict and one score. Needs "./looksfine up" running.
set -euo pipefail
cd "$(dirname "$0")/.."
BASE=http://127.0.0.1:8080
JAR=$(mktemp)
trap 'rm -f "$JAR"' EXIT
H=(-s -b "$JAR" -c "$JAR" -H "X-LooksFine: 1" -H "Content-Type: application/json")
sql() { docker exec looksfine-db psql -U looksfine -d looksfine -tAc "$1"; }
json() { jq -r "$1"; }

name="crash-$RANDOM$RANDOM"
curl "${H[@]}" -X POST $BASE/api/auth/signup -d "{\"name\":\"$name\",\"password\":\"crash-test-password\"}" >/dev/null
round=$(curl "${H[@]}" -X POST $BASE/api/rounds -d '{"mode":"GUIDED","challenge":1}' | json .id)
echo "1. Started round $round as $name. Waiting for the judge to set it up..."
until [[ $(curl "${H[@]}" $BASE/api/rounds/$round | json .status) == READY ]]; do sleep 2; done

# The fix: put the safe original of the planted file back.
file=src/main/java/com/example/payments/transfer/TransferService.java
original="targets/payments/$file"
line=$(grep -n '    public Receipt receipt(Long userId, Long transferId) {' "$original" | cut -d: -f1)
body=$(jq -n --arg path "$file" --rawfile code "$original" --argjson line "$line" \
    '{nothingWrong: false, files: {($path): $code}, markedFile: $path, markedLine: $line,
      explanation: "Anyone logged in can read other people'"'"'s receipts by changing the id."}')
submission=$(curl "${H[@]}" -X POST $BASE/api/rounds/$round/submissions -d "$body" | json .submissionId)
echo "2. Submitted fix $submission. Waiting until the judge is busy building it..."
until [[ $(sql "select stage from jobs where submission_id = $submission") == Building* ]]; do sleep 1; done
sleep 8
echo "   Job before the crash:  $(sql "select 'status=' || status || ' attempts=' || attempts || ' stage=' || stage from jobs where submission_id = $submission")"
echo "   Sandbox containers:    $(docker ps --filter label=looksfine.run --format '{{.Names}}' | tr '\n' ' ')"

echo "3. Killing the judge mid-job."
docker kill looksfine-judge >/dev/null
sleep 2
docker start looksfine-judge >/dev/null 2>&1 || true
echo "   Judge restarted. The old lease must run out (up to 60s) before the job is claimed again..."
until [[ $(sql "select attempts from jobs where submission_id = $submission") -ge 2 ]]; do sleep 2; done
echo "   Job claimed again:     $(sql "select 'status=' || status || ' attempts=' || attempts from jobs where submission_id = $submission")"
until [[ $(sql "select status from jobs where submission_id = $submission") =~ ^(DONE|FAILED)$ ]]; do sleep 2; done

echo "4. Result:"
echo "   Job:      $(sql "select 'status=' || status || ', attempts=' || attempts from jobs where submission_id = $submission")"
echo "   Verdicts: $(sql "select count(*) || ' row(s); passed=' || bool_and(passed) || '; ' || min(headline) from verdicts where submission_id = $submission")"
echo "   Scores:   $(sql "select count(*) || ' row(s); points=' || coalesce(max(points), 0) from scores where round_id = $round")"
echo "   Round:    $(sql "select status || ' / ' || outcome from rounds where id = $round")"
echo "   Leftover sandbox containers: $(docker ps -a --filter label=looksfine.run -q | wc -l | tr -d ' ')"
