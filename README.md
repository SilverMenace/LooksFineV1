# LooksFine

Find the security holes in code that passes its tests.

Site: https://silvermenace.github.io/LooksFineV1/ · Results write-up: [docs/RESULTS.md](docs/RESULTS.md)

![Every test passes. It still leaks. A pull request deletes an ownership check, passes every test and is approved with "Looks fine"; the attack then gets 200 OK.](docs/social.png)

**This public copy has the sample habits only:** habits 1 to 3 on payments and 1 to 2 on the clinic, each with its
first plant. The other habits, the model-written variants and every reviewer's raw answers stay in a private
repository, so the benchmark's cases stay unseen by future models. The results below cover the full set.

## In 30 seconds

LooksFine plants one lazy, AI-style mistake in a working Spring Boot app, a payments service or a clinic booking
service. Every test still passes.
You find the risky code, explain what an attacker could do, and fix it. Then real attacks run against your fix,
in a sandbox, and the app must still work.

The mistakes are the everyday kind: a receipt lookup that never asks whose receipt it is, a refund that only
checks you're logged in, an idempotency key that's accepted and then ignored. Normal tests check that the right
person can do the right thing. They rarely check that the wrong person can't.

Every planted hole is proven by a working attack (`./looksfine gate`), never by an AI's opinion. Every fix is
judged by running code. The same holes are also used as a benchmark, to measure what AI code reviewers and
free scanners miss.

There are two modes. In **Guided** mode, the attack has already happened, and you start from the damage ("Ravi
just read Asha's private receipt"). In **Hunt** mode there are no clues, and about one round in five has nothing
wrong at all. Three hints per round, each costing a few points. After a planted round, an optional interview
with a local model asks three follow-up questions about the code. It never changes your score.

## What it looks like

A real round on the command line (waits shortened):

![A real command-line round: play, a hint, the fix, then the judge builds it, runs the tests and attacks it](docs/demo.gif)

And in the browser, recorded by playing it (round, fix, verdict and replay are all real):

| The round | Checking the fix | The result |
|---|---|---|
| [![The round page: what happened, the code, the marked line](docs/screenshots/web-round.png)](docs/screenshots/web-round.png) | [![Live judging: build, tests, then the attacks](docs/screenshots/web-judging.png)](docs/screenshots/web-judging.png) | [![The result: the hole explained, where it was, and the attack replayed before and after](docs/screenshots/web-result.png)](docs/screenshots/web-result.png) |

## How it fits together

```
 browser ──▶ platform (Spring Boot, plain SQL) ──▶ Postgres ◀── judge worker ──▶ Docker
             no Docker access                      jobs table     the only part    │
                                                   (the queue)    with the socket  │
                                                                                   ▼
                                       per job, a private network with no way out:
                                         Postgres (fresh)   app (your code)   checker
                                                                              functional suite
                                                                              + 12 attacks, 2 ways each
```

The platform saves your answer and adds a row to a jobs table. The judge claims it (`FOR UPDATE SKIP LOCKED`,
with a lease), builds your code and runs its tests in a locked-down container, starts the app next to a fresh
database, and lets a separate checker container test every feature and run every attack. The verdict and the
score are written once, in one transaction. The browser follows along over server-sent events, and the result
page replays the real requests from before and after your fix.

The details, file by file: [docs/HOW_IT_WORKS.md](docs/HOW_IT_WORKS.md).

## Running it

Only Docker is needed on the host. Everything builds inside containers. Tested on a MacBook Air M4 with 16 GB,
with Colima set to 4 CPUs and 6 GB.

```
./looksfine setup          # build all images (run after any code change)
./looksfine up             # platform, its database and the judge worker: http://localhost:8080
./looksfine down           # stop them (data stays in the looksfine-pgdata volume)
```

The same game in the terminal, with no platform:

```
./looksfine play 1         # a guided round for habit 1 (--hunt, --clean; see docs/PLAYER_GUIDE.md)
./looksfine play 1 --app clinic   # the same on the clinic app (add --app clinic to the round's other commands)
./looksfine hint           # next hint for the current round
./looksfine check          # judge the current round's fix (--nothing-wrong in hunt mode)
./looksfine status | reveal | results
```

Checks on LooksFine itself:

```
./looksfine gate           # proof gate table for the whole catalogue
./looksfine selftest       # hostile submissions against the sandbox
./looksfine test-app       # the app's JUnit suite against a fresh Postgres (--app clinic for the clinic)
scripts/crash-test.sh      # kill the judge mid-job; nothing is lost or scored twice (needs "up")
./looksfine cleanup        # remove leftover LooksFine containers and networks
```

The benchmark ([docs/BENCHMARK.md](docs/BENCHMARK.md)):

```
./looksfine bench cases    # cases and their proof-gate status
./looksfine bench run gpt-oss-120b   # one AI reviewer over every case, 3 runs; resumes where it stopped
./looksfine bench scan     # Semgrep and SpotBugs + Find Security Bugs over every case
./looksfine bench report   # bench-results/report.md from the saved raw answers
./looksfine bench prompts  # each case's prompt as text, for a reviewer run another way
scripts/agent-review.sh sonnet 1   # a Claude model reviews every case through claude -p, with no tools
```

Every command works on the payments app unless you add `--app clinic`; the clinic's results go in
`gate-results/clinic/` and `bench-results/clinic/`.

The benchmark's AI reviewers need API keys in `.env` (see `.env.example`).

**The interview** needs a model, in one of two ways:

- **On your machine (the default).** Install [Ollama](https://ollama.com), run `ollama pull qwen3.5:9b` (about
  6 GB) and keep Ollama running. Nothing leaves your computer. Each step takes 20 to 60 seconds.
- **A free API key.** Groq or Cloudflare Workers AI, with gpt-oss-120b. Copy one of the two interview blocks from
  `.env.example` into `.env`, paste your key, and run `./looksfine up` again. Each step takes a second or two, and
  the questions are sharper. The code excerpts and your answers are sent to that provider, and the free limits
  allow a handful of interviews a day.

Any other OpenAI-style chat server works too: set `LOOKSFINE_INTERVIEW_URL`, `LOOKSFINE_INTERVIEW_MODEL` and
`LOOKSFINE_INTERVIEW_KEY` in `.env`. Without a model, the game works the same, minus the interview.

## Honest limits

- **Local only.** The judge runs strangers' code with the Docker socket nearby. The sandbox has a private
  network, no capabilities, a read-only filesystem, hard limits and a hostile self-test, but that isn't the
  same as being safe on the public internet. Don't host it.
- **Two apps, one style.** A payments service (12 habits) and a clinic booking service (11), planted mostly
  by one model (Claude Opus 5.5). Rounds on the same app give each other away: round 1's code shows the safe
  version of what round 2 removes.
- **Easy for strong models.** Most holes are one missing check in one obvious method. Free models miss many of
  them; Claude Sonnet catches nearly all. Harder plants (across files, or needing the business rules) are future
  work.
- **Answers are in the repository.** `habits/` holds every plant and attack, and `docs/ANSWERS.md` walks
  through the first three. A player with the repo open can read them. It's a game for friends, not an exam.
- **Checks are slow.** Each check builds the app, runs its tests and attacks it, one job at a time. Expect a
  minute or more.
- **Free models are slow and limited.** By default the interview runs on a 9B local model, so the feedback is
  useful but not wise, and it takes a while (a free Groq or Cloudflare key is faster and sharper). The benchmark depends on free tiers with daily caps, and those models can
  change or disappear.
- **The benchmark is small.** Fewer planted cases than the plan asked for, some habits with only one plant, and
  reviewers see one area of the app rather than the whole project. The ranges in the report are wide for that
  reason.

## Where the holes come from

```mermaid
flowchart LR
    W["A model writes a plant<br/>(Opus 5.5, then free models)"] --> G{"Proof gate<br/>builds · tests pass<br/>attack works, twice<br/>original is safe<br/>one hole only · small"}
    G -- fails --> X["Thrown away"]
    G -- passes --> P["Catalogue"]
    P --> Game["The game<br/>players find, explain, fix"]
    P --> Bench["The benchmark<br/>AI reviewers and scanners"]
```

A plant is only an idea until the gate has run it: the app must still build and pass its tests, the attack must
work on the planted version and fail on the original, and no other attack may succeed. Of 11 plants the free
models wrote for the clinic, 8 passed.

## Results

Each reviewer saw one area of the app (4 to 8 files) and was asked for a review, never told whether anything was
wrong. **Caught** is the share of planted holes found in the right method with the right type of problem, mean
over cases. **False alarms** is the share of clean cases where it reported something anyway. AI reviewers ran 3
times per case. Payments: 20 planted and 15 clean cases. Clinic: 25 planted and 6 clean.

| Reviewer | Payments: caught | false alarms | Clinic: caught | false alarms |
|---|---|---|---|---|
| Claude Sonnet 5.6 (via Claude Code) | 95% | **0%** | 100% | **6%** |
| Claude Haiku 5.5 (via Claude Code) | 97% | 64% | 100% | 61% |
| gpt-oss-120b (Groq) | 93% | 89% | 87% | 94% |
| gpt-oss-120b (Cloudflare) | 92% | 96% | 97% | 89% |
| nemotron-3.5-super | 87% | 19% | 89% | 37% |
| nemotron-3.5-lightning | 83% | 77% | 75% | 69% |
| qwen3.8-27b | 72% | 56% | 72% | 53% |
| glm-4.7-flash\* | 35% | 88% | 49% | 100% |
| gemini-4-helium\* | 95% | 14% | - | - |
| Semgrep | 0% | 0% | 0% | 0% |
| SpotBugs + Find Security Bugs | 5% | 13% | 8% | 17% |

\* Partial: free limits stopped glm-4.7-flash at 44 of 105 payments and 66 of 93 clinic answers, and
gemini-4-helium at 28 payments answers. Final results, 28 December 2026. The ranges are wide (Sonnet's 95% is 85
to 100%); they're in the full reports, [payments](docs/results/payments.md) and [clinic](docs/results/clinic.md),
with per-habit tables. Rebuild them from the saved answers with `./looksfine bench report`.

What it shows, in short (the full write-up is [docs/RESULTS.md](docs/RESULTS.md)):

- **Scanners miss these habits almost completely.** They look for dangerous calls; these holes are missing checks
  in ordinary business code.
- **A catch rate means little without the clean cases.** gpt-oss-120b catches about 9 in 10 holes and flags about
  9 in 10 clean cases. Haiku catches nearly everything and flags about 6 in 10 clean cases. Only Sonnet both catches
  the holes and stays quiet on clean code.
- **Strong models hit the ceiling.** Sonnet caught every clinic hole; its only payments misses were one habit it
  described correctly under another type's name. These holes separate free models; they don't separate top ones.
- **The quiet habits are the hardest.** An error response that leaks internal details was missed most often in
  both apps. Ownership and role checks were caught by almost every AI reviewer.
- **No clear sign that a model spots its own work**, or that Claude reviewers do better on Opus's plants (small
  samples).

How it's measured, and how to run it yourself: [docs/BENCHMARK.md](docs/BENCHMARK.md).

## More

- Playing: [docs/PLAYER_GUIDE.md](docs/PLAYER_GUIDE.md)
- How a submission flows, file by file: [docs/HOW_IT_WORKS.md](docs/HOW_IT_WORKS.md)
- Design choices, and what was rejected: [docs/DECISIONS.md](docs/DECISIONS.md)
- Questions about the project, with answers that point at the code: [docs/INTERVIEW.md](docs/INTERVIEW.md)
- Three parts to delete and rewrite to learn them: [docs/LEARN_BY_REWRITING.md](docs/LEARN_BY_REWRITING.md)
- The plan: [LOOKSFINE_PLAN.md](LOOKSFINE_PLAN.md)
