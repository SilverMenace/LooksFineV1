# How LooksFine works

This follows one submission, from the player pressing "Check my fix" to the verdict on the screen. Every file
and method named here exists; line numbers are approximate and drift as the code changes.

The short version: the browser talks only to the platform. The platform writes a row into a Postgres table and
never touches Docker. The judge takes that row, builds and attacks the code in throwaway containers, and
writes the verdict back. The browser watches the row change.

```
 browser (web/)                 platform (Spring Boot)              Postgres "looksfine"
 ─────────────                  ──────────────────────              ────────────────────
 Round.tsx submit() ──POST────▶ RoundController.answer
                                RoundService.answer / fix ─insert─▶ submissions, jobs (QUEUED)
 Round.tsx follow() ◀──SSE───── RoundController.events  ◀─poll 1s── jobs.stage, verdicts
                                                                        ▲        │
                                                                        │        │ claim: FOR UPDATE SKIP LOCKED
                                                       one transaction  │        ▼
                                judge worker (Worker.java, has the Docker socket)
                                  Worker.check
                                    └─ Sandbox.open      private --internal network, no host address
                                         ├─ build()      Postgres + build container: mvn, JUnit
                                         └─ check()      Postgres + app container + checker container
                                                            checker: FunctionalSuite + every Attack
                                  Verdict.of  ──▶ verdicts, scores, rounds (FINISHED), jobs (DONE)

 Result.tsx  ◀──GET /api/rounds/{id}/result── RoundService.result (diff, replay, score)
```

## 1. The click: `web/src/pages/Round.tsx`

The round screen keeps the player's work in a draft: edited files, the marked line and the explanation. The
draft is saved to `localStorage` under `looksfine.round.<id>` (`saveDraft`), so a refresh loses nothing.

"Check my fix" (or Cmd/Ctrl+Enter) calls `submit(false)`. It sends
`POST /api/rounds/{id}/submissions` with:

- `files`: every file the player touched, as full text;
- `markedFile`, `markedLine`: where they said the hole is (Alt+M in the editor, `markHere`);
- `explanation`: what an attacker could do.

In Hunt mode, "Nothing wrong here" calls `submit(true)` and sends only `{ nothingWrong: true }`.

All requests go through `web/src/api.ts`, which sends the session cookie and the `X-LooksFine: 1` header.

## 2. The platform accepts it: `RoundController` and `RoundService`

`platform/src/main/java/dev/looksfine/platform/rounds/RoundController.java`, `answer`, passes the request
straight to `RoundService.answer`. Before that, `auth/SessionGuard.java` has already run as a Spring MVC
interceptor on `/api/**`: `preHandle` finds the player from the cookie, and the inner `CsrfCheck` rejects any
state-changing request without the custom header.

`RoundService.answer` (`platform/.../rounds/RoundService.java`):

1. Loads the round with `select ... for update`, filtered by `player_id`, so a player can only answer their own
   round, and two answers sent at once are handled one after the other.
2. `requirePlayable`: the round must be `READY`.
3. Refuses if a `CHECK` job for this round is still `QUEUED` or `RUNNING`.
4. Goes to `nothingWrong` or `fix`.

`fix` does the platform's half of the checking:

- a mark and an explanation of at least 10 characters are required;
- only files whose text actually changed are kept;
- `SourceTree.withEdits` (`habits/.../source/SourceTree.java`) rejects any path that isn't an existing
  `.java` file under `src/main/java`, and any file over 200 KB;
- `Placement.isRightPlace` (`habits/.../source/Placement.java`) decides whether the mark is the right place:
  the right file, within 8 lines of a line the plant changed. This is stored as `place_correct`, a judged fact
  used for scoring, never shown before the round ends.

Then, in the same transaction, it inserts a `submissions` row and a `jobs` row
(`kind = 'CHECK'`, `status = 'QUEUED'`, `stage = 'Waiting for the judge'`), and returns
`{ submissionId, queued: true }`. The platform does no more. It has no Docker socket
(see `./looksfine up` in the `looksfine` script).

A "nothing wrong" answer never reaches the judge: `nothingWrong` decides it from the round row alone, writes the
verdict, and for a clean round finishes it and saves the score (`saveVerdict`, `finish`, `saveScore`).

## 3. The jobs table

`platform/src/main/resources/db/migration/V1__platform.sql` defines `jobs`: `kind` (`SETUP` or `CHECK`),
`status` (`QUEUED`, `RUNNING`, `DONE`, `FAILED`), `stage` (text shown to the player), `attempts`, and the
lease columns `locked_by` and `locked_until`. Two other tables make re-runs harmless:

- `verdicts` has `submission_id` as its primary key: one verdict per submission;
- `scores` has `round_id` as its primary key: one score per round.

## 4. The judge claims the job: `judge/.../Worker.java`

The judge runs as `looksfine/cli:local worker` (`Main.java`, case `"worker"`). `Worker.run` loops forever,
reconnecting to the database if it goes away.

`runOneJob` first takes `JobLock.tryAcquire`, a file lock in the shared state volume, so the worker never runs
a sandbox while the command line is running the gate or a check. Then `claim` runs one statement:

```sql
update jobs set status = 'RUNNING', attempts = attempts + 1, locked_by = ?, locked_until = now() + 60s ...
where id = (select id from jobs
            where status = 'QUEUED' or (status = 'RUNNING' and locked_until < now())
            order by id limit 1 for update skip locked)
returning ...
```

A `RUNNING` job whose lease has run out is claimable again. That is how a job survives a judge that died.

`process` then:

- gives up if the job has already had `MAX_ATTEMPTS` (3) tries (`giveUp` writes a "LooksFine couldn't check
  this answer. That's our fault, not yours" verdict and marks the job `FAILED`);
- calls `Sandbox.removeLeftovers`, which deletes every container, volume and network labelled
  `looksfine.run`, in case a crashed attempt left some behind;
- starts a heartbeat on a second connection that calls `extendLease` every 15 seconds;
- runs `check` (or `setUp`, see below); on any exception, `requeue` puts the job back as `QUEUED`.

## 5. The sandbox: build, test, attack

`Worker.check` reads the submitted files, rebuilds the code the player was given
(`original.withPlant(plant)`), and applies the edits with `SourceTree.withEdits` again. The judge checks the
paths itself and trusts nothing the platform passed on.

`Sandbox.open` (`judge/.../Sandbox.java`) creates a network with `--internal` (no route out) and
`com.docker.network.bridge.inhibit_ipv4=true` (the Docker host gets no address on it, so code inside can't reach
services on the host). Every container gets `withLimits`: user 10001, `--cap-drop ALL`,
`no-new-privileges`, memory, CPU and process limits, and a capped log. All of it runs through
`Docker.run`, which shells out to the `docker` command line with a timeout and keeps at most 512 KB of output.

**`Sandbox.build`** (stage "Building your code and running the project's tests"):

- `startDatabase` starts a fresh Postgres on tmpfs with a random password (`Secrets.random`);
- the sources are copied into a labelled volume by `load`, through a container that is created but never
  started (`docker cp` refuses read-only containers);
- the build container runs `Images.BUILD` with a read-only root filesystem, the sources mounted read-only, a 1 GB
  tmpfs, 2 GB of memory, 512 processes and a 4-minute timeout. Maven runs offline from a pre-filled repository
  (`docker/payments-build.Dockerfile`, `docker/build-app.sh`) and runs the app's own JUnit tests;
- the jar goes to `cappedVolume`, a 200 MB tmpfs volume, so code running during the tests can't fill the disk;
- the result is a `BuildResult`: compiled or not, tests run and failed, and the compiler errors or failing
  test names in the player's terms. Running out of memory, disk or processes is named as such.

**`Sandbox.check`** (stage "Starting the app, checking every feature, then attacking it"), only if the build
passed:

- another fresh Postgres, with new secrets;
- the app container runs the jar from the read-only volume, with made-up `JWT_SECRET`, `WEBHOOK_SECRET` and admin
  login;
- the checker container (`Images.CHECKER`) gets a random seed and `CHECKER_MODE=full`, and has 6 minutes.

## 6. The checker: `checker/.../CheckerMain.java`

The checker is its own container, so the player's code can't read the attacks or fake their results.
`CheckerMain.main` waits for `/actuator/health`, then builds a `World` (`habits/.../kit/World.java`): random
people, amounts and notes, all from the seed.

1. `FunctionalSuite.run` (`checker/.../FunctionalSuite.java`) checks every feature for the right person:
   sign-up, paying a friend, receipts, search, refunds, top-ups, password reset, the admin list, and that the
   ledger balances.
2. `runAttacks` runs every attack in `Attacks.all()` (`habits/.../attacks/Attacks.java`), both the `STANDARD`
   and the `VARIED` version, in an order shuffled by the seed (`Collections.shuffle(runs, world.random())`).
   Each returns an `AttackResult`: exploited or not, a one-line story, the HTTP exchanges for the replay, and an
   `error` if the attack couldn't even set itself up. Attacks check real damage, using the database where
   that is the ground truth (`kit/Db.java`).

It prints a `Report` as JSON between `Report.BEGIN` and `Report.END`. `Sandbox.parseReport` reads that from the
checker's output only. No report (a timeout or a crash) becomes "The checker didn't produce a report".

Every container is removed (`remove`, then `Sandbox.close`), and the network with them.

## 7. The verdict: `judge/.../Verdict.java`

`Verdict.of(habitId, build, run)` decides, in this order, and stops at the first failure:

1. it doesn't compile, or the build timed out;
2. the project's own JUnit tests fail;
3. the app didn't start (with its last 15 log lines);
4. a feature in the functional suite broke ("Your fix blocked the attack, but refunds stopped working.");
5. the planted attack, `STANDARD`, still works, or couldn't run;
6. the `VARIED` attack still works ("Closer. The obvious version of the attack is blocked, but the same hole
   can still be reached another way.");
7. any other habit's attack now works or errors ("your change opened a different hole somewhere else");
8. otherwise: "Fixed."

An attack that couldn't run is never a pass. The wording never says how the hidden attacks work. In a clean
round, `Verdict.forCleanRound` fails any fix, and only says whether it at least kept everything working.

## 8. Saving it, exactly once

Back in `Worker.check`, with autocommit off, in one transaction:

- `insert into verdicts ... on conflict (submission_id) do nothing`;
- if the fix passed, `finishRound` moves the round from `READY` to `FINISHED` with outcome `FIXED`. Only if that
  update changed a row does `saveScore` insert the score (`on conflict (round_id) do nothing`). Points come from
  `Scoring.fixed` (`habits/.../Scoring.java`, numbers in `habits/src/main/resources/scoring.properties`): level,
  hunt or guided, whether the *first* mark was right (`firstMarkCorrect`), hints, time, and wrong "nothing wrong"
  claims;
- in a clean round, any valid fix finishes the round as `CLEAN_FALSE_CLAIM`, with that score;
- `completeOrRollback` marks the job `DONE` only `where locked_by = <this worker> and status = 'RUNNING'`. If
  another worker took the job over after this one's lease ran out, nothing matches, and the whole transaction
  rolls back.

`scripts/crash-test.sh` kills the judge in the middle of a build and shows the job is claimed again, finishes,
and leaves one verdict and one score.

## 9. Live progress and the result

While the job runs, `Worker.stage` writes the current step into `jobs.stage`. `RoundController.events` is a
server-sent events stream: a virtual thread polls `RoundService.submission` once a second and sends each change
as a `progress` event, stopping at `DONE` or `FAILED`. On the page, `follow` listens with `EventSource` (which
is why login is a cookie and not a header); if the stream drops, it asks once with a plain `GET` and starts
following again. The three stage names in `STAGES` at the top of `Round.tsx` match the strings the worker
writes.

When the verdict arrives, `Round.tsx` shows the headline and details. If the round finished, it links to
`#/result/<id>`.

`web/src/pages/Result.tsx` loads `GET /api/rounds/{id}/result`, served by `RoundService.result`, which only
answers for a `FINISHED` round. It returns:

- the habit's title, explanation and rule;
- `changes`: the original and planted text of every file the plant touched, for the side-by-side view;
- `replay.before`: the exchanges of the attack that was run while setting up the round
  (`rounds.planted_evidence`);
- `replay.after`: the evidence from the best verdict on this round (a passing one first), with its headline;
- the first mark and whether it was right, the points and their breakdown.

`Replay` in `Result.tsx` reveals the requests one at a time (all at once under reduced motion), with "before"
on the left and "after" on the right. In each `Exchange` (`habits/.../kit/Exchange.java`) login tokens are
shown as a placeholder like "<Name's token>", so the replay leaks nothing reusable.

## How a round is set up

1. `web/src/pages/Home.tsx` sends `POST /api/rounds` with a mode and, for guided, a challenge number.
2. `RoundService.start` picks the habit and a random plant. In Hunt mode (open after
   `hunt-unlocks-after: 2` finished guided rounds, `application.yml`) a round is clean with chance
   `clean-round-chance: 0.2`. It inserts the round (`SETTING_UP`) and a `SETUP` job. A unique index allows one
   setup job per round.
3. `Worker.setUp` builds the planted code, then runs the checker once with `CHECKER_MODE=attack:hNN`. The
   planted attack must work, or the job fails. Its `story` ("Ravi just read Asha's private receipt...") and its
   exchanges are saved on the round, and the round becomes `READY`. A clean round runs a random attack too, so
   setting it up takes as long and gives nothing away.
4. While the round is `SETTING_UP`, `Round.tsx` reloads it every 2 seconds. After 3 failed attempts, `giveUp`
   marks it `BROKEN` and the page says that's LooksFine's problem, not the player's.
5. `RoundService.view` sends the code: `Content.given(plantId)` (the original with the plant applied, rebuilt
   from the catalogue each time) plus the project's tests, read only. The story goes only to guided rounds. In
   Hunt mode the feature and level stay hidden until the round ends.

Hints (`RoundService.hint`, text from `habits/.../Hints.java`) are the feature, then the file, then the method
and the question to ask. `hints_used` is updated with `where hints_used = ?`, so a double click can't take two.

The command-line game (`judge/.../Game.java`, `./looksfine play`) does the same with no platform: it writes the
round's code into `rounds/round-N` with every file given the same timestamp, and `check` runs the same
`Sandbox` and `Verdict`.

## The interview

After a planted round is finished, the result page shows `web/src/components/Interview.tsx`. It runs in the
platform, not the judge, under `platform/.../interview/`. It can't change a score: nothing in the package reads
or writes the `scores` table.

**Retrieval: `CodeSearch`.** It splits the code the player was given into methods (`JavaMethods`, in
`habits/.../source/`) and indexes them for BM25: identifier words, split at camel case, minus Java keywords and
filler (`words`, `IGNORED`). `InterviewService.excerpts` takes the planted method (`find`), then `related`:
up to two `callers` (methods that call it through a field named after its class, like
`transferService.receipt(...)`), then the best `search` hits for the planted code plus the habit's description
and question, skipping one- and two-line methods. That makes up to four excerpts, labelled C1 to C4.

**Asking: `InterviewService.start` and `ask`.** `start` claims the `interviews` row (`status = 'ASKING'`) and
hands `ask` to a single-thread executor: one model call at a time, because the laptop holds one copy of the
model. `ask` sends `Prompts.ASK_SYSTEM` and `Prompts.askUser` (the habit's facts and the excerpts) to the model,
with a JSON schema for exactly 3 questions, each naming an excerpt. `questions` checks the answer by code: three
questions, each pointing at a real excerpt, each 15 to 400 characters, ending in "?", no repeats. Each saved
`Turn` keeps the file, method, lines and code it came from, which the page shows. Two bad tries and the
interview fails with a message.

**Marking: `answer` and `mark`.** `answer` claims the row (`READY` to `MARKING`) so two answers can't land on the
same question. `mark` treats an answer under 10 characters as "missed" without asking the model. Otherwise
`Prompts.markUser` puts the player's text between `<answer-NONCE>` markers, where the nonce is random per call
and stripped from the answer first. `MARK_SYSTEM` tells the model the text is data, and that instructions or
requests for marks are rated "missed". `feedback` checks the reply: a verdict outside solid/partly/missed
becomes "missed", the comment is cut at 600 characters, and a follow-up question is kept only after "partly"
on a main question. `recoverStale` hands an answer back if marking was cut off for more than 5 minutes.

**The model: `LocalModel`.** One OpenAI-style client for `/chat/completions` with `response_format` set to a
strict JSON schema. The URL, model (default `qwen3.5:9b` in Ollama), key and `reasoning_effort` are config in
`application.yml`. `strip` removes a `<think>` block or a code fence if a model adds one anyway. With the
interview switched off or the model not running, the rest of the game is unchanged.

`scripts/interview-test.sh` plays two interviews, one honest and one made of injection attempts, and fails
unless every injection answer is rated "missed" and the player's points don't change.
