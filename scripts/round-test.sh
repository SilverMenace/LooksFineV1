#!/usr/bin/env bash
# Plays one guided round through the platform API exactly as the browser does: start, hint, a fix that
# breaks a feature, the real fix (watched live over server-sent events), then the result screen's data.
# Needs "./looksfine up" running.
set -euo pipefail
cd "$(dirname "$0")/.."
BASE=http://127.0.0.1:8080
JAR=$(mktemp)
trap 'rm -f "$JAR"' EXIT
H=(-s -b "$JAR" -c "$JAR" -H "X-LooksFine: 1" -H "Content-Type: application/json")
file=src/main/java/com/example/payments/transfer/TransferService.java

curl "${H[@]}" -X POST $BASE/api/auth/signup -d "{\"name\":\"round-$RANDOM$RANDOM\",\"password\":\"round-test-password\"}" >/dev/null
round=$(curl "${H[@]}" -X POST $BASE/api/rounds -d '{"mode":"GUIDED","challenge":1}' | jq -r .id)
echo "Round $round: waiting for the judge to set it up"
until [[ $(curl "${H[@]}" $BASE/api/rounds/$round | jq -r .status) == READY ]]; do sleep 2; done
curl "${H[@]}" $BASE/api/rounds/$round | jq -r '"  Brief: " + .story, "  Files: \(.files | map(select(.editable)) | length) editable, \(.files | map(select(.editable | not)) | length) read-only tests"'
echo "  Hint: $(curl "${H[@]}" -X POST $BASE/api/rounds/$round/hints | jq -r .text)"

given=$(curl "${H[@]}" $BASE/api/rounds/$round | jq -r --arg f "$file" '.files[] | select(.path == $f) | .content')
line=$(grep -n 'public Receipt receipt(' <<<"$given" | cut -d: -f1)

check() {  # $1 = file content, $2 = label
    local body submission
    body=$(jq -n --arg path "$file" --arg code "$1" --argjson line "$line" \
        '{nothingWrong: false, files: {($path): $code}, markedFile: $path, markedLine: $line,
          explanation: "Anyone logged in can read other people'"'"'s receipts by id."}')
    submission=$(curl "${H[@]}" -X POST $BASE/api/rounds/$round/submissions -d "$body" | jq -r .submissionId)
    echo "$2 (submission $submission), live progress:"
    curl -s -N -b "$JAR" --max-time 600 $BASE/api/submissions/$submission/events \
        | grep --line-buffered '^data:' | sed -u 's/^data://' | jq --unbuffered -r '"    [\(.status)] \(.stage // "")\(if .headline then " -> " + .headline else "" end)"'
}

broken=$(sed 's/        return transfers.findById(transferId)/        if (transferId > 0) { throw ApiException.notFound("Receipt"); } return transfers.findById(transferId)/' <<<"$given")
check "$broken" "1. A fix that blocks everyone"
check "$(cat targets/payments/$file)" "2. The real fix"

echo "Result screen data:"
curl "${H[@]}" $BASE/api/rounds/$round/result | jq -r '
  "  Habit:   \(.habit.title) (\(.habit.level))",
  "  Outcome: \(.outcome), \(.points) points \(.breakdown)",
  "  Marked:  \(.mark.file | split("/") | last) line \(.mark.line), right place: \(.mark.correct)",
  "  Diff:    \(.changes | length) file(s)",
  "  Replay:  before \(.replay.before | map("\(.method) \(.path) -> \(.status)") | join(", ")); after \(.replay.after | map("\(.method) \(.path) -> \(.status)") | join(", "))",
  "  Rule:    \(.habit.rule)"'
