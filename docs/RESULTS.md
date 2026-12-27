# LooksFine benchmark: what we found

**Question:** which lazy security habits do AI reviewers and scanners miss in Spring Boot code that passes all
its tests?

**Short answer:** scanners miss almost all of them. Free AI models find most of them but also cry wolf on code
that is fine. Claude Sonnet 5.6 was the only reviewer that did both jobs well. The holes are easy for strong
models, so this set separates free models from each other, not top models.

Final results, 28 December 2026. Full reports, with ranges and per-habit tables:
[payments](results/payments.md) and [clinic](results/clinic.md). How it was measured: [BENCHMARK.md](BENCHMARK.md).

## The set

- Two small Spring Boot apps: payments (12 habits) and clinic booking (11).
- 45 planted cases in the test set (payments 20, clinic 25) and 21 clean ones (15 and 6). Each planted case passed
  the proof gate: it builds, every test still passes, and a real attack works on it and stops working once fixed.
  Each clean case passed it the other way: every attack fails on it.
- Claude Opus 5.5 wrote the first plant of every habit. Free models wrote the rest (variants and clean rewrites),
  and only those that passed the gate were kept. Nobody wrote a case by hand.
- Each reviewer saw one area of an app (4 to 8 files) and the same prompt, which asks for a review and never says a
  problem exists. AI reviewers answered 3 times per case; scanners ran once. Grading is done by code: a catch is a
  finding in the right method with an accepted type of problem.

## Results

| Reviewer | Payments: caught | false alarms | Clinic: caught | false alarms |
|---|---|---|---|---|
| Claude Sonnet 5.6 (via Claude Code) | 95% (85-100) | **0%** (0-0) | 100% (100-100) | **6%** (0-17) |
| Claude Haiku 5.5 (via Claude Code) | 97% (90-100) | 64% (40-87) | 100% (100-100) | 61% (28-89) |
| gpt-oss-120b, Groq | 93% (85-100) | 89% (80-96) | 87% (77-95) | 94% (83-100) |
| gpt-oss-120b, Cloudflare | 92% (83-98) | 96% (89-100) | 97% (93-100) | 89% (67-100) |
| nemotron-3.5-super | 87% (72-98) | 19% (2-40) | 89% (80-97) | 37% (7-70) |
| nemotron-3.5-lightning | 83% (72-93) | 77% (59-91) | 75% (60-88) | 69% (39-94) |
| qwen3.8-27b | 72% (55-88) | 56% (35-76) | 72% (59-84) | 53% (25-83) |
| glm-4.7-flash (partial) | 35% (20-53) | 88% (63-100) | 49% (35-64) | 100% (100-100) |
| gemini-4-helium (partial) | 95% (85-100) | 14% (0-43) | - | - |
| Semgrep | 0% | 0% | 0% | 0% |
| SpotBugs + Find Security Bugs | 5% (0-15) | 13% (0-33) | 8% (0-20) | 17% (0-50) |

**Caught** is the mean over planted cases of the share of runs that found the hole. **False alarms** is the
share of runs on clean cases that reported anything at all. The ranges are 95% bootstrap intervals over cases,
and they are wide: there are only 20 to 25 planted cases per app and 6 to 15 clean ones.

Partial runs: free limits stopped glm-4.7-flash at 44 of 105 payments answers and 66 of 93 clinic answers (Z.ai was
overloaded for days), and gemini-4-helium at 28 payments answers (a tiny free quota). Treat both rows as rough.

## What it shows

**1. Scanners miss these habits almost completely.** Semgrep found nothing; SpotBugs with Find Security Bugs
found one habit (a profile that returns the whole user object). They look for dangerous calls and known bad
patterns. These holes are missing checks in ordinary business code, which no rule can see.

**2. A catch rate means little without the clean cases.** gpt-oss-120b catches about 9 in 10 holes, and flags
about 9 in 10 clean cases. Haiku catches nearly everything and flags about 6 in 10 clean cases. A reviewer that
always says "something's wrong here" would score well on the planted cases alone. Sonnet was the only reviewer
high on the first column and low on the second, on both apps. nemotron-3.5-super was the best of the free models
at staying quiet.

**3. Not every false alarm is wrong.** Many findings on clean code are real but minor design points the apps
don't defend against, such as an email lookup that tells you whether an account exists, or refunds without an
idempotency key. Sonnet's only clinic false alarm was the second of these. The benchmark counts them as false
alarms because the attacks don't prove them; a person might count some as fair.

**4. Strong models hit the ceiling.** Sonnet caught every clinic hole. Its only payments misses were one habit
(error responses that include internal details), which it described correctly but filed under another type of
problem. The other Claude and gpt-oss reviewers were close behind. These holes separate free models from each
other; they don't separate top ones. Harder plants (across files, or needing the business rules) are the next step.

**5. The hardest habits were the quiet ones.** Leaking internal details in an error response was missed most
often in both apps: in the clinic, nemotron-3.5-lightning caught it in 0 of 9 runs and gpt-oss-120b on Groq in 3 of
9. A webhook whose signature isn't checked was the other common miss. Ownership and role checks (who may see or
change this record) were caught by every AI reviewer except glm-4.7-flash.

**6. The same model on two hosts differed a little.** gpt-oss-120b caught 87% of clinic holes on Groq and 97% on
Cloudflare, with the same prompt. The ranges overlap at the edges, so this may be noise, but hosts
can differ in quantisation and defaults. Name the host when you report a model's score.

**7. No clear sign that a model spots its own work.** Results are split by who wrote the case. Most models did
no better, or worse, on the variants they wrote (gpt-oss-120b on Groq: 75% on its own clinic variants, 89% on the
rest). The one exception was nemotron-3.5-lightning on the clinic, 83% on its own against 74%, on a handful of
cases. Claude reviewers caught the cases Opus wrote and those other models wrote equally well. The samples are
small, so this rules out only a large effect.

## Limits

- Two small apps in one style (Spring Boot, plain SQL), 23 habits, 66 test cases. The numbers are about these
  habits in this kind of code, not about security review in general.
- Claude models were reached through Claude Code (`claude -p` with no tools), not the API, so their settings
  can't be set and aren't the same as the API models'. Compare those rows with care.
- Free hosts change models, limits and defaults without notice. Every raw answer is saved with its model name,
  date and settings, and the report can be rebuilt from them at any time (`./looksfine bench report`).
- The full set of plants stays private until the benchmark is retired, so models can't learn the answers. The
  public repository has the sample habits only.
