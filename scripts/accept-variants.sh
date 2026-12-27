#!/usr/bin/env bash
# Moves candidate variants that passed the proof gate into the catalogue (planted) or bench/clean (clean
# rewrites). Reads the latest gate run, which must be a gate --extra run of the same app. APP=clinic for the clinic.
# A plant keeps its fingerprint when it moves, so its gate result still counts. Run ./looksfine setup after.
set -euo pipefail
cd "$(dirname "$0")/.."
APP=${APP:-payments}
# Payments keeps its results at the top of each folder (as before there was a second app), others in a subfolder.
sub=$([[ $APP == payments ]] || echo "/$APP")
gate=gate-results$sub/latest.json
variants=bench-results$sub/variants
catalogue=habits/src/main/resources/catalogue/$APP
clean=judge/src/main/resources/bench/clean
[[ -f "$gate" ]] || { echo "No $gate. Run the gate with --extra on $variants first." >&2; exit 1; }

jq -e '.originalSafe' "$gate" >/dev/null || { echo "The latest gate run found the original app not clean." >&2; exit 1; }
accepted=0
while IFS= read -r id; do
    file=$(find "$variants" \( -path $variants/failed -o -path $variants/accepted \) -prune -o -name "$id.txt" -type f -print | head -1)
    [[ -n "$file" ]] || { echo "  $id passed, but its file is gone; skipped"; continue; }
    habit=$(sed -n 's/^habit: *//p' "$file" | head -1)
    if [[ "$habit" == clean-* ]]; then
        cp "$file" "$clean/$id.txt"
        echo "$id" >> "$clean/index.txt"
        echo "  $id -> bench/clean"
    else
        dir=$(grep -m1 "^$habit-" "$catalogue/index.txt")
        letter=""
        for l in b c d e f g h i j k l m n o p q r s t u v w x y z; do
            if [[ ! -f "$catalogue/$dir/plant-$l.txt" ]]; then letter=$l; break; fi
        done
        [[ -n "$letter" ]] || { echo "  $habit has no free plant letter; skipped $id"; continue; }
        cp "$file" "$catalogue/$dir/plant-$letter.txt"
        jq --arg l "$letter" '.plants += [$l]' "$catalogue/$dir/habit.json" > "$catalogue/$dir/habit.json.new"
        mv "$catalogue/$dir/habit.json.new" "$catalogue/$dir/habit.json"
        echo "  $id -> $dir/plant-$letter.txt"
    fi
    mkdir -p $variants/accepted
    mv "$file" $variants/accepted/
    accepted=$((accepted + 1))
done < <(jq -r '.rows[] | select([.checks[] | . == true] | all) | .plant' "$gate")
# Candidates that failed go aside, so the next gate run doesn't check them again.
failed=0
while IFS= read -r id; do
    file=$(find "$variants" -path $variants/failed -prune -o -name "$id.txt" -type f -print | head -1)
    [[ -n "$file" ]] || continue
    mkdir -p $variants/failed
    mv "$file" $variants/failed/
    failed=$((failed + 1))
done < <(jq -r '.rows[] | select([.checks[] | . == true] | all | not) | .plant' "$gate")
echo "Accepted $accepted variant(s); moved $failed that failed to $variants/failed."
echo "Next: ./looksfine setup, then ./looksfine bench cases"
