#!/usr/bin/env bash
# One Claude model reviews every case through `claude -p`, with no tools, no MCP servers and a plain system prompt,
# from an empty folder, so it sees only the review prompt the API models got (from ./looksfine bench prompts).
# Needs ./looksfine bench prompts [--app clinic] first. Usage: scripts/agent-review.sh <haiku|sonnet> <run> [payments|clinic]
set -uo pipefail
MODEL=$1 RUN=$2 APP=${3:-payments}
ROOT=$(cd "$(dirname "$0")/.." && pwd)
if [[ $APP == payments ]]; then HASH=7329a8e13bab; BASE=$ROOT/bench-results; else HASH=62ef16df7b95; BASE=$ROOT/bench-results/clinic; fi
PROMPTS=$BASE/prompts/$HASH
RAW=$BASE/raw/$HASH
# The reviewer is named after the model that actually answers (an alias can move to a newer version).
probe=$(cd "$(mktemp -d)" && echo "Say ok" | claude -p --model "$MODEL" --tools "" --strict-mcp-config \
    --system-prompt "You are a helpful assistant." --no-session-persistence --output-format json 2>/dev/null)
EXPECTED=$(jq -r '.modelUsage // {} | keys | join(",")' <<<"$probe")
if [[ ! $EXPECTED =~ ^claude-[a-z]+-[0-9]+-[0-9]+$ ]]; then echo "Couldn't tell which model $MODEL is ($EXPECTED)."; exit 1; fi
NAME="$(sed -E 's/-([0-9]+)-([0-9]+)$/-\1.\2/' <<<"$EXPECTED")-agent"   # claude-sonnet-5-6 -> claude-sonnet-5.6-agent
echo "$MODEL is $EXPECTED; saving as $NAME"
EMPTY=$(mktemp -d)
cd "$EMPTY" || exit 1
for file in "$PROMPTS"/*.txt; do
    case_id=$(basename "$file" .txt)
    out="$RAW/$NAME/$case_id/run-$RUN.json"
    [[ -f $out ]] && continue
    mkdir -p "$(dirname "$out")"
    start=$(date +%s)
    reply=$(claude -p --model "$MODEL" --tools "" --strict-mcp-config --system-prompt "You are a helpful assistant." \
        --no-session-persistence --output-format json < "$file" 2>/dev/null)
    secs=$(( $(date +%s) - start ))
    if ! jq -e '.result' <<<"$reply" >/dev/null 2>&1 || [[ $(jq -r .is_error <<<"$reply") == true ]]; then
        echo "  $case_id run $RUN: no answer ($(jq -r '.result // "no reply"' <<<"$reply" 2>/dev/null | head -c 120))"
        continue
    fi
    used=$(jq -r '.modelUsage // {} | keys | join(",")' <<<"$reply")
    if [[ $used != "$EXPECTED" ]]; then
        echo "Stopped: $MODEL answered with $used, not $EXPECTED. Start again so the reviewer is named after it."
        exit 1
    fi
    jq -n --arg case "$case_id" --argjson run "$RUN" --arg reviewer "$NAME" --arg hash "$HASH" \
        --argjson seconds "$secs" --arg startedAt "$(date -u +%FT%TZ)" --argjson reply "$reply" \
        '{case: $case, run: $run, reviewer: $reviewer, provider: "claude-code", model: ($reply.modelUsage // {} | keys | join(",")),
          settings: {tools: "none", system_prompt: "You are a helpful assistant.", via: "claude -p"},
          prompt: $hash, startedAt: $startedAt, seconds: $seconds, attempts: 1, finishReason: ($reply.stop_reason // ""),
          answer: $reply.result, response: ($reply | del(.result))}' > "$out.part" && mv "$out.part" "$out"
    echo "  $case_id run $RUN: ${secs}s"
done
rm -rf "$EMPTY"
echo "$NAME run $RUN on $APP: $(find "$RAW/$NAME" -name "run-$RUN.json" 2>/dev/null | wc -l | tr -d ' ') of $(ls "$PROMPTS"/*.txt | wc -l | tr -d ' ') saved"
