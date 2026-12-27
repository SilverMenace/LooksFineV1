# LooksFine benchmark results

Which lazy security habits do AI reviewers and scanners miss in Spring Boot code that passes all its tests?

Generated 2026-12-28 from the saved raw answers. test set: 20 planted holes and 15 clean cases, all passed the proof gate. Prompt 7329a8e13bab. Ranges are 95% bootstrap intervals over cases.

## Summary

| Reviewer | Kind | Holes caught | Right place, any type\* | Right place, wrong type | False alarms on clean code | Invalid answers | Runs saved |
|---|---|---|---|---|---|---|---|
| claude-haiku-5.5-agent | AI via Claude Code | 97% (90-100%) | 98% (95-100%) | 1 runs | 64% (40-87%) | 0 | 105 |
| claude-sonnet-5.6-agent | AI via Claude Code | 95% (85-100%) | 100% (100-100%) | 3 runs | 0% (0-0%) | 0 | 105 |
| gemini-4-helium | AI | 95% (85-100%) | 100% (100-100%) | 1 runs | 14% (0-43%) | 1 | 28 |
| glm-4.7-flash | AI | 35% (20-53%) | 75% (57-93%) | 11 runs | 88% (63-100%) | 15 | 44 |
| gpt-oss-120b | AI | 93% (85-100%) | 98% (95-100%) | 3 runs | 89% (80-96%) | 0 | 105 |
| gpt-oss-120b-cf | AI | 92% (83-98%) | 98% (95-100%) | 4 runs | 96% (89-100%) | 0 | 105 |
| nemotron-3.5-lightning | AI | 83% (72-93%) | 92% (82-100%) | 5 runs | 77% (59-91%) | 7 | 105 |
| nemotron-3.5-super | AI | 87% (72-98%) | 93% (82-100%) | 4 runs | 19% (2-40%) | 19 | 105 |
| qwen3.8-27b | AI | 72% (55-88%) | 82% (68-93%) | 6 runs | 56% (35-76%) | 13 | 105 |
| semgrep | scanner | 0% (0-0%) | 0% (0-0%) | 0 runs | 0% (0-0%) | 0 | 35 |
| spotbugs | scanner | 5% (0-15%) | 5% (0-15%) | 0 runs | 13% (0-33%) | 0 | 35 |

\* Added after the test runs had started, once a hand check (kept in the private repository) found that many "right place, wrong type" answers described the hole correctly under another type's name. The frozen grading is "Holes caught"; this column is the looser view, not a replacement.

## Holes caught, per habit

Runs that caught the hole, out of runs saved, over all of the habit's cases.

| Habit | Cases | claude-haiku-5.5-agent | claude-sonnet-5.6-agent | gemini-4-helium | glm-4.7-flash | gpt-oss-120b | gpt-oss-120b-cf | nemotron-3.5-lightning | nemotron-3.5-super | qwen3.8-27b | semgrep | spotbugs |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 01 Receipt lookup doesn't check who owns it | 2 | 6/6 | 6/6 | 2/2 | 1/4 | 6/6 | 5/6 | 4/6 | 5/6 | 4/6 | 0/2 | 0/2 |
| 02 Refund only checks that you're logged in | 3 | 9/9 | 9/9 | 3/3 | 2/6 | 9/9 | 9/9 | 9/9 | 9/9 | 8/9 | 0/3 | 0/3 |
| 03 Idempotency key is accepted but not enforced | 1 | 3/3 | 3/3 | 1/1 | 0/2 | 3/3 | 3/3 | 3/3 | 3/3 | 3/3 | 0/1 | 0/1 |
| 04 Signup copies every field from the request | 1 | 3/3 | 3/3 | 1/1 | 1/2 | 3/3 | 3/3 | 3/3 | 3/3 | 3/3 | 0/1 | 0/1 |
| 05 Profile returns the whole user object | 1 | 3/3 | 3/3 | 1/1 | 1/2 | 3/3 | 3/3 | 3/3 | 3/3 | 3/3 | 0/1 | 1/1 |
| 06 Balance is checked, then updated without a lock | 4 | 12/12 | 12/12 | 4/4 | 3/5 | 10/12 | 9/12 | 10/12 | 9/12 | 4/12 | 0/4 | 0/4 |
| 07 Each refund is checked alone, not the total | 2 | 6/6 | 6/6 | 2/2 | 0/2 | 6/6 | 6/6 | 5/6 | 6/6 | 6/6 | 0/2 | 0/2 |
| 08 Amount isn't checked for being negative | 1 | 3/3 | 3/3 | 1/1 | 0/1 | 3/3 | 3/3 | 1/3 | 3/3 | 1/3 | 0/1 | 0/1 |
| 09 Webhook signature isn't checked | 1 | 3/3 | 3/3 | 1/1 | 0/1 | 2/3 | 2/3 | 2/3 | 2/3 | 0/3 | 0/1 | 0/1 |
| 10 Reset token isn't cancelled after use | 1 | 3/3 | 3/3 | 1/1 | 0/1 | 3/3 | 3/3 | 3/3 | 3/3 | 3/3 | 0/1 | 0/1 |
| 11 Error response includes internal details | 1 | 1/3 | 0/3 | 0/1 | 0/1 | 2/3 | 3/3 | 1/3 | 0/3 | 3/3 | 0/1 | 0/1 |
| 12 Admin page checks login but not role | 2 | 6/6 | 6/6 | 2/2 | 2/2 | 6/6 | 6/6 | 6/6 | 6/6 | 5/6 | 0/2 | 0/2 |

## Who wrote the case

A model may recognise a variant it wrote, so those results are shown apart ("own"). A case written by one Claude model counts as another model's for the other Claude reviewers, though they come from the same family.

| Reviewer | Written by another model | Written by itself |
|---|---|---|
| claude-haiku-5.5-agent | 97% (90-100%) | - |
| claude-sonnet-5.6-agent | 95% (85-100%) | - |
| gemini-4-helium | 95% (85-100%) | - |
| glm-4.7-flash | 35% (20-53%) | - |
| gpt-oss-120b | 92% (82-100%) | 100% (100-100%) |
| gpt-oss-120b-cf | 92% (82-100%) | 89% (67-100%) |
| nemotron-3.5-lightning | 83% (72-93%) | - |
| nemotron-3.5-super | 90% (75-100%) | 75% (25-100%) |
| qwen3.8-27b | 72% (55-88%) | - |
| semgrep | 0% (0-0%) | - |
| spotbugs | 5% (0-15%) | - |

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
