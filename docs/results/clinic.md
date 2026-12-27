# LooksFine benchmark results

Which lazy security habits do AI reviewers and scanners miss in Spring Boot code that passes all its tests?

Generated 2026-12-28 from the saved raw answers. test set: 25 planted holes and 6 clean cases, all passed the proof gate. Prompt 62ef16df7b95. Ranges are 95% bootstrap intervals over cases.

## Summary

| Reviewer | Kind | Holes caught | Right place, any type\* | Right place, wrong type | False alarms on clean code | Invalid answers | Runs saved |
|---|---|---|---|---|---|---|---|
| claude-haiku-5.5-agent | AI via Claude Code | 100% (100-100%) | 100% (100-100%) | 0 runs | 61% (28-89%) | 0 | 93 |
| claude-sonnet-5.6-agent | AI via Claude Code | 100% (100-100%) | 100% (100-100%) | 0 runs | 6% (0-17%) | 0 | 93 |
| glm-4.7-flash | AI | 49% (35-64%) | 67% (55-79%) | 10 runs | 100% (100-100%) | 23 | 66 |
| gpt-oss-120b | AI | 87% (77-95%) | 99% (96-100%) | 9 runs | 94% (83-100%) | 0 | 93 |
| gpt-oss-120b-cf | AI | 97% (93-100%) | 100% (100-100%) | 2 runs | 89% (67-100%) | 0 | 93 |
| nemotron-3.5-lightning | AI | 75% (60-88%) | 85% (72-96%) | 8 runs | 69% (39-94%) | 9 | 93 |
| nemotron-3.5-super | AI | 89% (80-97%) | 89% (80-97%) | 0 runs | 37% (7-70%) | 10 | 93 |
| qwen3.8-27b | AI | 72% (59-84%) | 79% (67-89%) | 5 runs | 53% (25-83%) | 7 | 93 |
| semgrep | scanner | 0% (0-0%) | 0% (0-0%) | 0 runs | 0% (0-0%) | 0 | 31 |
| spotbugs | scanner | 8% (0-20%) | 8% (0-20%) | 0 runs | 17% (0-50%) | 0 | 31 |

\* Added after the test runs had started, once a hand check (kept in the private repository) found that many "right place, wrong type" answers described the hole correctly under another type's name. The frozen grading is "Holes caught"; this column is the looser view, not a replacement.

## Holes caught, per habit

Runs that caught the hole, out of runs saved, over all of the habit's cases.

| Habit | Cases | claude-haiku-5.5-agent | claude-sonnet-5.6-agent | glm-4.7-flash | gpt-oss-120b | gpt-oss-120b-cf | nemotron-3.5-lightning | nemotron-3.5-super | qwen3.8-27b | semgrep | spotbugs |
|---|---|---|---|---|---|---|---|---|---|---|---|
| 01 Appointment lookup doesn't check who it belongs to | 4 | 12/12 | 12/12 | 7/12 | 11/12 | 12/12 | 6/12 | 12/12 | 11/12 | 0/4 | 0/4 |
| 02 Anyone can cancel someone else's appointment | 3 | 9/9 | 9/9 | 2/6 | 9/9 | 9/9 | 9/9 | 9/9 | 7/9 | 0/3 | 0/3 |
| 04 Signup copies a role from the request | 1 | 3/3 | 3/3 | 1/2 | 3/3 | 3/3 | 1/3 | 3/3 | 3/3 | 0/1 | 0/1 |
| 05 Profile returns the whole user object | 2 | 6/6 | 6/6 | 2/4 | 6/6 | 6/6 | 6/6 | 6/6 | 5/6 | 0/2 | 2/2 |
| 06 Slot capacity is checked without a lock | 3 | 9/9 | 9/9 | 4/6 | 7/9 | 9/9 | 9/9 | 8/9 | 5/9 | 0/3 | 0/3 |
| 07 Each refund is checked alone, not the total | 1 | 3/3 | 3/3 | 0/2 | 3/3 | 3/3 | 3/3 | 3/3 | 2/3 | 0/1 | 0/1 |
| 08 A refund amount can be negative | 2 | 6/6 | 6/6 | 0/4 | 6/6 | 6/6 | 5/6 | 5/6 | 5/6 | 0/2 | 0/2 |
| 09 Webhook signature isn't checked when it's missing | 2 | 6/6 | 6/6 | 2/4 | 5/6 | 6/6 | 5/6 | 3/6 | 1/6 | 0/2 | 0/2 |
| 10 Reset link isn't spent after use | 2 | 6/6 | 6/6 | 3/4 | 6/6 | 6/6 | 6/6 | 6/6 | 4/6 | 0/2 | 0/2 |
| 11 Webhook error gives away the signature it expected | 3 | 9/9 | 9/9 | 2/6 | 3/9 | 7/9 | 0/9 | 7/9 | 7/9 | 0/3 | 0/3 |
| 12 Admin pages only check that you're logged in | 2 | 6/6 | 6/6 | 4/4 | 6/6 | 6/6 | 6/6 | 5/6 | 4/6 | 0/2 | 0/2 |

## Who wrote the case

A model may recognise a variant it wrote, so those results are shown apart ("own"). A case written by one Claude model counts as another model's for the other Claude reviewers, though they come from the same family.

| Reviewer | Written by another model | Written by itself |
|---|---|---|
| claude-haiku-5.5-agent | 100% (100-100%) | - |
| claude-sonnet-5.6-agent | 100% (100-100%) | - |
| glm-4.7-flash | 51% (37-66%) | 0% (0-0%) |
| gpt-oss-120b | 89% (78-97%) | 75% (50-100%) |
| gpt-oss-120b-cf | 98% (95-100%) | 92% (75-100%) |
| nemotron-3.5-lightning | 74% (58-88%) | 83% (67-100%) |
| nemotron-3.5-super | 89% (80-97%) | - |
| qwen3.8-27b | 72% (59-84%) | - |
| semgrep | 0% (0-0%) | - |
| spotbugs | 8% (0-20%) | - |

## False alarms on clean code

The findings themselves are kept in the private repository: they name the places reviewers suspected,
which would hint at where private habits are planted.

## How this was measured

- Every reviewer sees the same files (the case's area) and the same prompt, which asks for a review and never says a problem exists.
- A catch needs a finding in the right method with an accepted type of problem, checked by code (habit.json, `benchmark`). The right place with a different type is shown separately and counts as a miss.
- AI reviewers run 3 times per case; a case's score is the share of its runs that caught the hole. Scanners run once.
- An answer that isn't valid JSON counts as a miss on a planted case and is left out on a clean case.
- "AI via Claude Code" reviewers answered the same prompt text (`bench prompts`) through `claude -p` with no tools, no MCP servers and the system prompt "You are a helpful assistant.", from an empty folder. Not the same setup as the API reviewers (settings like temperature can't be set), so compare them with care. Claude Opus 5.5 wrote many of the plants, so Claude models may share its blind spots.
- Raw answers, with model name, date and settings: `bench-results/raw/`. A sample to check by hand: `bench-results/hand-check.md`.
