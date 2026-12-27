# Interview questions about LooksFine

25 questions an interviewer could reasonably ask about this project, with short, honest answers that point at
the code. Some are about what works. Several are about what doesn't, because those are the ones worth
rehearsing. Line numbers are approximate.

## Design

### 1. What is LooksFine, in a minute?

A game and a benchmark built on one idea: plant one lazy, AI-style security mistake in a working Spring Boot
payments or clinic app, so every test still passes, and see who finds it. A player finds the risky line, explains the
attack and fixes it. The fix is judged only by running code: the app is rebuilt, its tests and a functional
suite must pass, and the real attacks must fail. The same planted holes are given to AI reviewers and scanners
to measure what they miss. The habits are in `habits/src/main/resources/catalogue/payments/`, the attacks in
`habits/src/main/java/dev/looksfine/habits/attacks/`.

### 2. Why is every hole proven by an attack, not by a model or a reviewer?

Because "a model said so" isn't evidence. Each attack is a Java class that does the damage over HTTP and checks
the result against the response or the database. For example, `ReceiptOwnerAttack.run` counts a leak only if the
response holds the victim's email and the exact amount. The proof gate (`judge/.../ProofGate.java`) then
requires the attack to fail on the original and work on the plant. AI is used only for the interview and for
writing candidate variants, and a variant still has to pass the gate.

### 3. Why does only the judge talk to Docker?

The Docker socket is the most dangerous thing on the machine: whoever holds it effectively has root on the
host. So exactly one part has it. The platform, which faces the browser, gets no socket (`./looksfine up` in
the `looksfine` script), and talks to the judge only through the `jobs` table (`RoundService.fix` inserts a row
and returns). If the platform is compromised, the attacker gets a database, not the host.

### 4. Why two test suites, JUnit in the app and a functional suite in the checker?

The JUnit tests run in the same JVM as the player's code, so player code could in principle notice the tests and
behave differently. The checker's `FunctionalSuite` runs from its own container over HTTP, where player code
can't see it or touch it. Both must pass. Both suites deliberately skip the "wrong person can't" checks, or
the plants would fail them. That gap is the point of the project (`docs/DECISIONS.md`, "Normal tests
deliberately skip the wrong-person checks").

### 5. How is a hole planted, and why that format?

A plant is a text file with a file, a method and exact FIND/REPLACE blocks (for example
`catalogue/payments/h01-receipt-owner/plant-a.txt`). `Plant.applyTo` (`habits/.../Plant.java:47`) rejects a plant whose
FIND text isn't found exactly once. It's easy to review by eye, and it fails loudly instead of fuzzily, which
unified diffs don't. The cost: any edit to the original near a plant breaks that plant until its FIND text is
updated.

## The sandbox

### 6. What does the sandbox do to contain player code?

Each job gets its own Docker network created with `--internal` and `inhibit_ipv4` (`Sandbox.open`), a fresh
Postgres on tmpfs with random secrets (`startDatabase`, `Secrets.random`), and containers started through
`withLimits` (`Sandbox.java:297`): a non-root user, `--cap-drop ALL`, `no-new-privileges`, memory and swap
caps, CPU and process limits, a capped log. Code-running containers have a read-only root filesystem and a
small tmpfs. Files move through labelled volumes, and the build output goes to a 200 MB tmpfs volume
(`cappedVolume`). No host folder, socket or real secret is mounted. `Docker.run` kills commands on timeout and
keeps at most 512 KB of output.

### 7. What stops player code from reaching the internet, the host or the platform's database?

The sandbox network is `--internal`, so there is no route out. `inhibit_ipv4` gives the Docker host no
address on that network: without it, the self-test found the VM's SSH port reachable (comment in
`Sandbox.open`). The platform's Postgres is on a different network (`looksfine`), with no published port.
`judge/src/main/resources/hostile/reach-platform.txt` tries to reach it by name and through the gateway.

### 8. How do you know the sandbox holds?

`./looksfine selftest` (`SelfTest.run`) sends hostile submissions through the real build-and-run pipeline:
endless loop, memory hog, process bomb, huge output, internet access, reading files, reaching the platform, and
filling the disk (`hostile/index.txt`). Each one prints a marker if it escapes, and the self-test checks that
Docker is still healthy and that nothing was left behind. It's a test of the cases I thought of, not a proof.
The disk-fill case exists only because a security review found the jar volume was on the VM's disk.

### 9. The judge has the Docker socket. Isn't that a hole in itself?

Yes, and it's accepted on purpose. The judge is trusted local code. It never accepts network connections, and
it only starts containers it labels itself (`Sandbox.LABEL`). A bug in the judge, such as a container argument
built from player input, would be a host compromise. That's one reason the plan keeps the live judge off the
public internet (plan section 12). Rootless Docker or a microVM would be the next step. Neither is done.

### 10. Could a player fake a passing verdict?

Not easily, but the defences have limits:

- The checker is a separate container, and only its output is parsed for the report (`Sandbox.parseReport`).
- The judge re-applies the edits itself and trusts nothing the platform passed on (`Worker.check` calls
  `SourceTree.withEdits` again).
- An attack that couldn't run is never a pass (`Verdict.of`, the `error() == null` checks).
- Data, ids and attack order are random per run (`World`, `Collections.shuffle` in `CheckerMain.runAttacks`).

The weak spot: the app and the checker use the same database user and password (`Sandbox.check`), and
several attacks read the database as ground truth. A determined player could write code that edits rows to
hide the damage. It would have to stay consistent with the functional suite's ledger checks, which makes it
hard, but it isn't impossible. A read-only database role for the checker would close most of it.

## The queue and crash safety

### 11. Why is the job queue a Postgres table? How does a worker claim a job?

The plan rules out Redis and Kafka, and the database was already there. `Worker.claim` (`Worker.java:126`) is
one `update ... where id = (select ... for update skip locked) returning ...`. It takes the oldest job that is
`QUEUED`, or `RUNNING` with an expired lease, sets `locked_by` and a 60-second `locked_until`, and adds one to
`attempts`. `SKIP LOCKED` means two workers never take the same row. There is only one worker today, but the
SQL doesn't rely on that.

### 12. What happens if the judge is killed in the middle of a job?

The job stays `RUNNING` with a lease that's no longer renewed. The heartbeat (`extendLease`, every 15 s, on its
own connection) has died with the process. After 60 s the job can be claimed again. The next attempt first
runs `Sandbox.removeLeftovers`, which deletes every container, volume and network with the `looksfine.run`
label. After 3 attempts `giveUp` writes a plain "our fault, not yours" verdict, or marks a setup `BROKEN`.
`scripts/crash-test.sh` does exactly this, with `docker kill`, and prints the job, verdict and score rows.

### 13. How do you make sure a job never records or scores twice?

There are three layers, in `Worker.check`:

1. `verdicts` is keyed by `submission_id` and `scores` by `round_id` (`V1__platform.sql`). Both inserts use
   `on conflict do nothing`.
2. `finishRound` only moves a round from `READY` to `FINISHED`, and the score is saved only if that update
   changed a row.
3. Everything is one transaction, and `completeOrRollback` commits only if
   `locked_by = this worker and status = 'RUNNING'`. If another worker took over after a lost lease, the whole
   result is rolled back.

On the platform side, `RoundService.answer` locks the round row (`for update`) and refuses a second answer while
a check is queued or running. `hint` uses `where hints_used = ?`, so a double click takes one hint.

### 14. How does the browser follow progress, and why server-sent events?

The worker writes its stage into `jobs.stage` (`Worker.stage`). `RoundController.events` opens an `SseEmitter`,
and a virtual thread polls `RoundService.submission` once a second and sends each change. The page listens with
`EventSource` (`follow` in `Round.tsx`) and falls back to one plain `GET` if the stream drops. SSE is enough
because the traffic is one-way. Pushing from the judge would mean the judge must reach the platform, and today
it only needs the database. The cost is a poll per open stream per second, which is fine for a handful of
friends.

## The proof gate

### 15. What does the proof gate check?

For every plant (`ProofGate.checkPlant`): 1) it builds; 2) JUnit and the functional suite pass on both the
original and the plant; 3) the habit's attack, both variants, fails on the original and works on the plant;
4) every other attack still fails on the plant, so there is exactly one hole; 5) the results are identical
across runs, each with a fresh database and a new seed; 6) the change is small and only touches the habit's
`allowedFiles`. The original must also pass `originalIsSafe`. It prints a table and saves the raw results,
with fingerprints of the code, to `gate-results/`.

### 16. Why insist on "exactly one hole"?

Otherwise the game and the benchmark lie. A plant that opens two holes would let a player fix the wrong one and
fail for reasons they can't see, and would let a reviewer "catch" a different problem from the one being
graded. It came up for real: the obvious plant for habit 6 would also have broken idempotency, so it was planted
another way (`docs/DECISIONS.md`, "Habit 6 is planted so it opens only one hole").

### 17. How do you stop a fix that just blocks the one request in the brief?

Every attack has a `VARIED` version that reaches the same hole another way (`Attack.Variant`). For habit 1,
the varied attack has the victim as the recipient, and the stranger guesses the id by stepping back from their
own receipt (`ReceiptOwnerAttack.run`). `Verdict.of` fails a fix that blocks only the standard one, with
"Closer...". Names, amounts and ids change every run. According to `DECISIONS.md`, the varied attacks caught both
realistic wrong fixes tried, but that's two tries, not a proof.

### 18. How is a race-condition attack reliable enough for "same result in 3 runs"?

It sends bursts of parallel requests, a few times, and stops as soon as the database shows the impossible state.
On the safe app the row lock makes that state impossible, so it can never pass by luck there. The gate's
stability check is what tells you whether that's enough. Honest caveat: it's tuned on one laptop's Docker VM,
and a much slower or faster machine could change the odds.

## The benchmark

### 19. How is an AI reviewer's answer graded?

By code, in `Grader.grade` (`judge/.../bench/Grader.java:35`). The answer must be JSON findings with a file,
method, type and why (`Finding.parse`). On a planted case, a catch needs a finding in one of the case's places
(habit.json `benchmark.locations` plus the plant's own method) and one of the habit's accepted types. The right
place with the wrong type is `PLACE_ONLY`, reported separately and counted as a miss. On a clean case, any
finding is a false alarm. An unreadable answer is `INVALID`: a miss on a planted case, left out on a clean
one.

### 20. How do you report uncertainty, and why that way?

A case's score is the share of its 3 runs that caught the hole (`Graded.score`). The headline is the mean over
cases, and the 95% range is a bootstrap over cases: 4,000 resamples, fixed seed 42 (`BenchReport.rate`,
`BenchReport.java:213`). A Wilson interval over all runs was rejected, because it treats 3 runs of one case as 3
independent cases and overstates the confidence. The intervals will be wide, because there aren't many cases.

### 21. How do you avoid tuning the prompt on the test set?

The cases are split in `judge/src/main/resources/bench/split.json` (`tune` or `test`, read in `Cases.load`). The
prompt was adjusted on the tune set only, then frozen. Its hash names the folder every answer is saved under
(`RawStore.path`), so an answer to a different prompt can't be counted by mistake. One grading change was made
on the tune set (habit 10 accepts three types), and it's written down in `DECISIONS.md`.

### 22. Free models are slow and flaky. How is a run resumable?

`Bench.review` goes run by run, then case by case, and skips any answer already saved (`RawStore.has`). Each
answer is written as soon as it arrives, to a `.part` file that is then moved into place (`RawStore.save`). The
client (`ModelClient`) waits up to 6 minutes, retries with waits from 20 s up to 320 s, and stops cleanly with a
"run the same command later" message. The report is built only from the saved files (`BenchReport.write`).

### 23. What's weak about the benchmark?

Several things:

- It's small. The plan asked for about 50 planted and 15 clean cases. `DECISIONS.md` records 26 planted and 18
  clean, and habits 4, 8 and 11 have one plant each, so the per-habit numbers say very little.
- It's two apps in one style, with one model's idea of "lazy" (Claude Opus 5.5 wrote the first plants).
- Reviewers see one area of 4 to 8 files, not the project. That was forced by Groq's token limit, and it can
  hide context a real reviewer would have.
- The grading is strict about type and method names. `PLACE_ONLY` makes that visible, but a sample still has to
  be checked by hand (`hand-check.md`).
- Variants written by a model may be recognised by the same model. They're reported apart, but there are few.
- Temperature is each provider's default, and free-tier models change without notice.

## The interview

### 24. Where's the RAG, and why BM25 instead of embeddings?

`CodeSearch` (`platform/.../interview/CodeSearch.java`) splits the round's code into methods and ranks them with
BM25 over identifier words, split at camel case. `InterviewService.excerpts` takes the planted method, up to two
`callers` (found by a regex for `fieldNamedAfterClass.method(`), then the best `search` hits. That gives up to 4
excerpts, and each question must name one (`InterviewService.questions`). Embeddings would mean a second model
on a 16 GB laptop, and results nobody can explain. For one small app, shared words are enough, and every hit can
be explained by the words it shares with the query. Callers were added because a three-line controller method
shares almost no words with anything.

### 25. How do you stop a player from talking the interviewer into full marks, and what's left?

The main defence is structural: the interview can't give marks. Nothing in the `interview` package reads or
writes `scores`, and the leaderboard is a sum over `scores` (`PlayerStats`). On top of that:

- the answer goes to the model between `<answer-NONCE>` markers with a random nonce, stripped from the answer
  first (`Prompts.markUser`), and `MARK_SYSTEM` says the text is data, and rates instructions as "missed";
- the reply must match a JSON schema, and `InterviewService.feedback` checks it again: an unknown verdict becomes
  "missed", and a follow-up question is kept only after "partly", so an injection can't steer the next question;
- answers under 10 characters never reach the model.

`scripts/interview-test.sh` fails unless every injection answer is rated "missed" and the points are unchanged.
What's left: the feedback text and the rating are still a 9B model's opinion, so a clever injection could earn a
"solid" that the player sees. It's worth nothing, but it's not impossible. And the test covers the injections I
wrote, not every possible one.
