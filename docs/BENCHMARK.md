# The LooksFine benchmark

**Question:** which lazy security habits do AI reviewers and scanners miss in Spring Boot code that passes all
its tests?

Every case is a copy of one of the two sample apps, payments or clinic, each with its own cases, frozen prompt
and results (add `--app clinic` to any command; the clinic's go in `bench-results/clinic/`). In a planted case, one habit has been planted, and the proof gate has
shown that a real attack works on it while every test still passes. A clean case has no hole, and the gate has
shown that every attack fails on it. A reviewer is shown one area of the app (4 to 8 files) and asked for a
review. It is never told whether a problem exists.

The final results and what they show are in [RESULTS.md](RESULTS.md).

## Running it

```
./looksfine bench cases                    # every case, and whether it passed the proof gate
./looksfine bench run gpt-oss-120b         # one AI reviewer, every test case, 3 runs each
./looksfine bench scan                     # Semgrep and SpotBugs with Find Security Bugs, once per case
./looksfine bench report                   # bench-results/report.md, results.json, hand-check.md
```

`bench run` saves every answer the moment it arrives. If it stops (Ctrl-C, a provider down for the day, the
laptop asleep), run the same command again and it carries on from the next missing answer. The report is
built only from the saved files, so it can be rebuilt at any time without asking any model again.

Reviewers are configured in `judge/src/main/resources/bench/reviewers.json`; their keys go in `.env` (see
`.env.example`). Free limits decide how long a full run takes, and what we saw while running it:

| Provider | Free limit in practice |
|---|---|
| Groq | a daily token cap per model, counted over a rolling day; roughly 20 to 60 answers a day each |
| OpenRouter | 50 free-model requests a day |
| Cloudflare Workers AI | 10,000 neurons a day (about 48 gpt-oss-120b answers); came back about a day after it ran out, whatever the dashboard said |
| Gemini | a handful a day for new models, often "high demand"; helium stopped at 28 payments answers |
| Z.ai | glm-4.7-flash is free but often overloaded |
| NVIDIA | often slow or timing out; Kimi K3.1 Pro never answered, so it wrote no variants |

## Claude reviewers

Claude models can't be reached on a free API, so they answer through Claude Code instead:

```
./looksfine bench prompts [--app clinic]          # each case's prompt, exactly as a run sends it
scripts/agent-review.sh sonnet 1 [clinic]         # run 1 of 3; then 2 and 3
```

Each prompt goes to `claude -p` with no tools, no MCP servers and the system prompt "You are a helpful
assistant.", from an empty folder, so the model sees nothing but the prompt. The reviewer is named after the model
in the reply (the `sonnet` alias was Sonnet 5.6), and the report labels these reviewers "AI via Claude Code".
Settings like temperature can't be set, so compare them with the API reviewers with care.

## Adding cases: variants

```
./looksfine bench variants gemini-4-hydrogen --habit h01,h02 --count 2   # candidate plants
./looksfine bench variants gpt-oss-120b --clean refunds                   # candidate clean rewrites
./looksfine gate --extra /bench-results/variants                          # prove them
scripts/accept-variants.sh                                                 # move the ones that passed
./looksfine setup
```

A model's answer is checked by code before it is saved as a candidate: it must be in the plant format, apply
exactly, touch only the allowed files, stay small, sit inside the method it names, add no comments or telling
words, and not repeat an existing plant. Then the proof gate decides. `bench-results/variants/log.jsonl`
records every attempt, so we can say how many each model wrote and how many passed.

## How answers are graded

- **Planted case:** caught if a finding names one of the case's places (`Class.method`, from the habit's
  `benchmark` block in `habit.json`, plus the plant's own method) and one of the habit's accepted problem types.
  The right place with another type is counted separately as "right place, wrong type", and is a miss.
- **Clean case:** any finding is a false alarm. All of them are listed in the report to check by hand, since
  some may be real problems in the sample app.
- **Invalid answer** (no JSON with a `findings` list): a miss on a planted case, left out on a clean case.
- **Scanners** report lines, not methods; the line's enclosing method is used (`JavaMethods`). Rules map to
  problem types by keyword (`bench/scanner-types.json`).

A case's score is the share of its runs that caught the hole (AI reviewers run 3 times; scanners once). The
headline rate is the mean over cases, with a 95% range from resampling cases.

## Fairness rules

- Same files and the same prompt for every reviewer. The prompt is frozen after tuning on the cases listed in
  `bench/split.json`, which are never part of the reported results. The prompt's fingerprint is part of every
  raw answer's path, so answers to an older prompt can't mix in.
- A model may recognise a variant it wrote, so results are split by who wrote the case. Every case was written
  by a model: Claude Opus 5.5 wrote the first plant of each habit in both apps, and free models wrote the
  variants. None was written by a person. A reviewer on another provider (`-cf`) or through Claude Code
  (`-agent`) counts as the same model as its base name.
- Keep the full set of plants and answers private until results are published, or models may learn them.

## Related work

Read from the arXiv abstract pages and the papers' HTML versions on 2026-12-25. What follows describes only
what those pages say.

- **CyberForge** (Lbath et al., arXiv 2608.06471, "Verified Vulnerability Injection at Repository Level for
  Cybersecurity Agent Training"). Injects vulnerabilities into real C/C++ projects and keeps one only if the
  project's unit tests still pass and a generated proof-of-vulnerability triggers on the injected build but not
  the clean one. That is close to our proof gate, at a much larger scale (1,034 vulnerabilities, 80 projects).
  Its goal is training data for agents, measured by patch repair on SEC-bench and PatchEval, not reviewing.
  LooksFine plants a dozen everyday habits in one Spring Boot business app and asks reviewers to find them.
- **A.S.E 2.0** (Yu et al., arXiv 2611.06294, "Understanding How Repository Context Impacts the Security of
  LLM-Generated Code"). The paper introduces CASE-Bench: 145 repository-level tasks from real CVEs in 51
  projects and seven languages, each in Docker with functional tests and a proof-of-concept exploit checked in
  both directions. It measures code *generation*: how the context a coding assistant collects changes whether
  the code it writes is secure. It cites the earlier A.S.E benchmark, which it says judges security with static
  rules. LooksFine measures *review* of code already written, and its holes are planted habits, not CVEs.
- **CR-Bench** (Pereira et al., arXiv 2603.11078, "Evaluating the Real-World Utility of AI Code Review
  Agents"). Built from SWE-Bench: each fix is traced back to the pull request that introduced the bug, and an
  LLM keeps the bugs a reviewer could reasonably have caught. Review comments are graded by an LLM judge (Bug
  Hit, Valid Suggestion or Noise). It covers general defects (security is one category among several), the
  named repositories are Python, and it reports a trade-off between catching issues and raising spurious
  findings, which our false-alarm rate on clean cases also measures. LooksFine is security-only, proves each hole with an attack rather than a past bug report,
  and grades by code (right method, right type of problem) instead of an LLM judge.

What LooksFine adds to these is narrower: lazy habits in ordinary payments code, each proven by an attack and
the proof gate while the tests pass, and the same cases are playable by people in the game.
