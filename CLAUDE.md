# LooksFine

Find the security holes in code that passes its tests.

The full plan is in [LOOKSFINE_PLAN.md](LOOKSFINE_PLAN.md). Read it before changing anything. Choices made along the way are in [docs/DECISIONS.md](docs/DECISIONS.md).

## Layout

| Folder | What it is |
|---|---|
| `targets/payments` | The first sample app, a Spring Boot payments service (standalone Maven project). Must stay safe. |
| `targets/clinic` | The second sample app, a clinic booking service (same stack). Must stay safe. Written by Sonnet 5.5, reviewed for real holes |
| `habits` | Per app (`apps/<app>`, `catalogue/<app>`): habits, hints, plants, the attacks, the functional suite and the app's `World`. `SampleApp` is how every tool reaches an app |
| `checker` | Runs the functional suite and the attacks over HTTP, inside the run network |
| `judge` | The `looksfine` command line (gate, play, check, selftest, bench) and the judge worker that takes jobs from the platform's queue. The only part that talks to Docker. The benchmark is its `bench` package (resources in `judge/src/main/resources/bench`) |
| `platform` | Main API (Spring Boot, plain SQL): players, rounds, submissions, scores, profile, leaderboard, and the interview (code search plus the local model, `interview` package). Queues jobs; never touches Docker |
| `web` | React + TypeScript + Vite + Monaco. Built into the platform image |
| `docker` | Dockerfiles for every image |
| `docs` | Decisions, player guide, answers |

## Commands

Only Docker is needed on the host. Everything builds inside containers.

```
./looksfine setup          # build all images (run after any code change)
./looksfine up             # start the platform, its database and the judge worker: http://localhost:8080
./looksfine down           # stop them (data stays in the looksfine-pgdata volume)
./looksfine selftest       # hostile submissions against the sandbox
scripts/crash-test.sh      # kill the judge mid-job and show nothing is lost or scored twice (needs "up")
scripts/interview-test.sh  # the interview on the local model, with honest and injection answers (needs "up" and Ollama)
scripts/round-test.sh      # one payments round through the API: hint, a fix that breaks a feature, the real fix (needs "up")
scripts/app-round-test.sh clinic 1   # one round on any app, fixed with the original code; must score FIXED (needs "up")
./looksfine gate           # proof gate table for the whole catalogue
./looksfine test-app       # run the payments app's JUnit suite against a fresh Postgres
./looksfine play 1         # start a guided round for habit 1 (--hunt, --clean; see docs/PLAYER_GUIDE.md)
./looksfine hint           # next hint for the current round
./looksfine check          # judge the current round's fix (--nothing-wrong in hunt mode)
./looksfine status | reveal | results
./looksfine cleanup        # remove any leftover LooksFine containers and networks
./looksfine bench cases    # benchmark cases and their proof-gate status (docs/BENCHMARK.md)
./looksfine bench run gpt-oss-120b   # one AI reviewer over every case, 3 runs; resumes where it stopped
./looksfine bench scan     # Semgrep and SpotBugs + Find Security Bugs over every case
./looksfine bench report   # bench-results/report.md from the saved raw answers
scripts/agent-review.sh sonnet 1   # a Claude model reviews every case via claude -p, no tools (after bench prompts)

# Every command works on the payments app unless you add --app clinic, e.g.:
./looksfine gate --app clinic           # results in gate-results/clinic/
./looksfine test-app --app clinic
./looksfine bench run gpt-oss-120b --app clinic   # answers in bench-results/clinic/

# Tools unit tests (habits, checker, judge), without the wrapper:
docker run --rm -v looksfine-m2-dev:/root/.m2 -v "$PWD":/work -w /work maven:3-eclipse-temurin-25 mvn -B package
```

## Rules (from section 3 of the plan)

1. Work one step at a time (plan section 9). Stop at the end of each step, show the "done when" checks with real output, and wait for a go-ahead.
2. Never start a step there may not be budget to finish.
3. Never fake a result, hard-code a pass, or skip a failing check. If something can't be done, say so.
4. No paid services. Everything runs locally or on a free tier.
5. Secrets live in `.env` (git-ignored). Keep `.env.example` up to date.
6. Attacks only target containers the judge itself created. Never accept an outside URL or address to attack.
7. Prefer simple, explainable code. No library, service or pattern the plan doesn't need.
8. Record each important choice in `docs/DECISIONS.md` (chosen, rejected, why; 3 to 5 lines).
9. Written **LooksFine** in text, `looksfine` in folders/packages/databases. One-liner: "Find the security holes in code that passes its tests." Dry, a little funny, never mocks the player.

Also:
- Only the judge talks to Docker. The platform (Step 2) never gets access.
- Planted code must look natural: no odd comments, telling names or leftover clues.
- The answers (`docs/ANSWERS.md`, `habits/`) must never leak into a player's round folder.
- After changing a sample app's tests, run `./looksfine setup`: the build sandbox images bake each app's tests in.
- An app's tagged tests (`@Tag`: parallel, safety) are hidden from players (`PlayerFiles`).

Fixed stack: Java 25, Spring Boot 4.2.x, Maven, Postgres, Flyway, React + TypeScript + Vite, Monaco, Docker.
