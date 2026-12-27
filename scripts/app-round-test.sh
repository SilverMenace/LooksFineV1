#!/usr/bin/env bash
# One guided round, end to end, through the platform's API: start it, wait for the judge to plant the hole,
# check that no tagged test is shown, then put back the original code as the fix and wait for the verdict.
# The original app is safe, so the fix must pass and the round must be scored as fixed.
# Usage: scripts/app-round-test.sh [app] [habit]   e.g. scripts/app-round-test.sh clinic 1   (needs "./looksfine up")
set -euo pipefail
cd "$(dirname "$0")/.."
APP=${1:-payments}
HABIT=${2:-1}
BASE=http://127.0.0.1:8080
JAR=$(mktemp); VIEW=$(mktemp)
trap 'rm -f "$JAR" "$VIEW"' EXIT
H=(-s -b "$JAR" -c "$JAR" -H "X-LooksFine: 1" -H "Content-Type: application/json")

curl "${H[@]}" -X POST $BASE/api/auth/signup -d "{\"name\":\"round-$RANDOM$RANDOM\",\"password\":\"round-test-password\"}" >/dev/null
round=$(curl "${H[@]}" -X POST $BASE/api/rounds -d "{\"app\":\"$APP\",\"mode\":\"GUIDED\",\"challenge\":$HABIT}" | jq -r .id)
echo "Round $round ($APP, habit $HABIT): setting up"
until [[ $(curl "${H[@]}" $BASE/api/rounds/$round | jq -r .status) =~ READY|BROKEN ]]; do sleep 2; done
view=$(curl "${H[@]}" $BASE/api/rounds/$round)
printf "%s" "$view" > "$VIEW"
[[ $(jq -r .status <<<"$view") == READY ]] || { echo "FAIL: the round couldn't be set up (docker logs looksfine-judge)"; exit 1; }
[[ $(jq -r .app <<<"$view") == "$APP" ]] || { echo "FAIL: round is on $(jq -r .app <<<"$view")"; exit 1; }

tagged=$(jq '[.files[] | select(.editable | not) | select(.content | contains("@Tag("))] | length' <<<"$view")
echo "Tests shown: $(jq '[.files[] | select(.editable | not)] | length' <<<"$view"), tagged: $tagged"
[[ $tagged == 0 ]] || { echo "FAIL: a tagged test is shown to the player"; exit 1; }

# The fix: every file that differs from the original, put back.
answer='{"nothingWrong":false,"files":{},"explanation":"Put back the check that was missing."}'
while IFS= read -r path; do
    answer=$(jq --arg p "$path" --rawfile t "targets/$APP/$path" --slurpfile v "$VIEW" '
        ($v[0].files[] | select(.path == $p) | .content) as $given
        | if $given == $t then . else .files[$p] = $t | .markedFile = $p | .markedLine = 1 end' <<<"$answer")
done < <(jq -r '.files[] | select(.editable) | .path' <<<"$view")
echo "Planted in: $(jq -r '.files | keys | join(", ")' <<<"$answer")"
[[ $(jq '.files | length' <<<"$answer") -gt 0 ]] || { echo "FAIL: no file differs from the original"; exit 1; }

submission=$(curl "${H[@]}" -X POST $BASE/api/rounds/$round/submissions -d "$answer" | jq -r .submissionId)
echo "Submission $submission: judging"
until [[ $(curl "${H[@]}" $BASE/api/submissions/$submission | jq -r .passed) != null ]]; do sleep 5; done
verdict=$(curl "${H[@]}" $BASE/api/submissions/$submission)
result=$(curl "${H[@]}" $BASE/api/rounds/$round/result)
echo "Verdict: $(jq -c '{passed, headline}' <<<"$verdict")"
echo "Result:  $(jq -c '{app, outcome, points, feature}' <<<"$result")"
[[ $(jq -r .passed <<<"$verdict") == true && $(jq -r .outcome <<<"$result") == FIXED ]] || { echo "FAIL"; exit 1; }
echo "PASS"
