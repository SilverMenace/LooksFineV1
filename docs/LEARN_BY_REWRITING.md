# Learn it by rewriting it

The plan says: pick three small parts, delete them, and write them again yourself. Reading code you didn't
write teaches less than you think. These three were chosen because each one holds an idea the rest of the
project depends on, and each has a check that tells you, by running code, whether you got it right.

Before you start:

- Keep a copy of the original file, or work on a git branch. You'll want to compare.
- After any change, run `./looksfine setup`. The images bake in the app and the tools, so without a rebuild
  you'd be testing the old code.
- The fastest check for all three is the tools' unit tests (no wrapper, about a minute):

  ```
  docker run --rm -v looksfine-m2-dev:/root/.m2 -v "$PWD":/work -w /work maven:3-eclipse-temurin-25 mvn -B package
  ```

## 1. Sending money: `TransferService.send`

**Where:** `targets/payments/src/main/java/com/example/payments/transfer/TransferService.java`, the `send` method
(about 30 lines). Delete the body and keep the signature, `SendResult send(Long senderUserId, TransferRequest
request, String idempotencyKey)`.

**What it does, in order:**

1. Finds the sender's and the recipient's account *ids*, not the entities (`accountIdOf`,
   `users.findByEmail`). A missing recipient is a 404. Paying yourself is a 422.
2. Locks both accounts with `ledger.lock(senderId, recipientId)`. That's `SELECT ... FOR UPDATE`, ordered by id
   (`AccountRepository.lockAll`), so two transfers in opposite directions can't deadlock.
3. *After* the lock, checks the idempotency key: if this sender already used it, returns the earlier receipt
   with `created = false`. If the key was used for a different recipient or amount, that's a 409
   (`sameRequestOrThrow`).
4. Checks the balance on the locked account (`sender.canPay`).
5. `ledger.move(Journal.Kind.TRANSFER, sender, recipient, amount)` writes one journal with two entries that sum
   to zero and updates both cached balances.
6. Saves the `Transfer` with the journal id and returns the receipt with `created = true`.

**What to keep in mind:**

- **Load accounts only through the lock.** If Hibernate already holds an account from an earlier read in the
  same transaction, the locking query hands back that cached copy with its old balance, and the lock protects
  nothing (`docs/DECISIONS.md`, "Accounts are only ever loaded through the locking query").
- **The idempotency check must come after the lock.** There's no unique index on the key. The lock on the
  sender's row is what stops two parallel retries from both missing the earlier transfer. Checking before
  the lock is one of the realistic wrong fixes the varied attack for habit 3 catches.
- **The amount's positivity lives only in `TransferDtos.TransferRequest`** (`@DecimalMin("0.01")`), not in the
  database. Don't count on it in `send`, and don't move it either.
- `@Transactional` on `send` matters. `Ledger.lock` and `Ledger.move` are `Propagation.MANDATORY` and throw
  without a transaction.
- **Plants are exact text.** Habit 3 is planted in `send` by find-and-replace
  (`catalogue/payments/h03-idempotency-key/plant-a.txt`), and so are some habits kept in the private repository. If your version reads
  differently, those plants stop applying. Either rewrite it to the same text (that's a fine exercise in
  itself: write it, then diff), or update the FIND blocks. Changing the original also drops every benchmark case
  until the gate has been run again (`DECISIONS.md`, "A case counts only if the proof gate passed that exact
  code").

**How to check it:**

```
./looksfine setup
./looksfine test-app              # every JUnit test, including LedgerConcurrencyTest
./looksfine gate --habit h03      # the original must still be safe against every attack, and the plants must still apply and work
```

`test-app` runs the `@Tag("concurrency")` tests the normal build skips:
`parallelPaymentsNeverOverdrawOrUnbalanceTheLedger`, `racingToSpendTheSameMoneyOnlyLetsOneWin` and
`parallelRetriesWithOneIdempotencyKeyPayOnce`. The gate's first line, "Original app: ... every attack fails",
is the one that says your version is safe. If a plant no longer applies, the tools' unit tests fail first
(`BenchTest`, `InterviewTest` apply every plant to the real app).

## 2. The verdict: `Verdict.of`

**Where:** `judge/src/main/java/dev/looksfine/judge/Verdict.java`, `of(String habitId, BuildResult build,
Sandbox.RunOutcome run)` (about 60 lines). Leave `invalid`, `forCleanRound` and `find` alone, or rewrite
`forCleanRound` afterwards. It calls `of("none", ...)`.

**What it does:** turns what actually ran into one pass or fail and one sentence the player can act on. The
order of the checks is the design:

1. Doesn't compile, or the build timed out (`build.compiled()`, `build.timedOut()`).
2. Compiles, but the project's own tests fail (`build.testsPassed()`), with how many.
3. The app didn't start (`report.appStarted()`), with its last 15 log lines.
4. A feature in the functional suite broke. If the attack is also blocked, say so: "Your fix blocked the
   attack, but refunds stopped working."
5. The planted attack's `STANDARD` version still works, or couldn't run.
6. The `VARIED` version still works: "Closer...".
7. Another habit's attack now works or errors: "a different hole somewhere else", without saying which.
8. Otherwise, pass.

**What to keep in mind:**

- **An attack that couldn't run is not blocked.** `AttackResult.error()` is set when the attack's own setup
  failed, for instance because the fix broke signup. A missing result is also not blocked. Treating either as
  a pass is the classic mistake, and the easiest way to let a broken fix through.
- **Broken features are reported before the attack.** A fix that deletes the feature blocks every attack.
- **Don't reveal the hidden attacks.** The verdict can say "reached another way" or "a different hole". It must
  not name the request, the other habit or the data used (plan section 7).
- `evidence` is the standard attack's exchanges. The result page uses it as the "after" side of the replay,
  so return it on failures too.
- The worker and the command-line game both call this (`Worker.check`, `Game.check`).

**How to check it:**

```
# unit tests, including VerdictTest
docker run --rm -v looksfine-m2-dev:/root/.m2 -v "$PWD":/work -w /work maven:3-eclipse-temurin-25 mvn -B package
./looksfine setup
./looksfine up
scripts/round-test.sh             # a fix that breaks a feature, then the real fix, through the platform
```

`judge/src/test/java/dev/looksfine/judge/VerdictTest.java` covers the cases above:
`passesOnlyWhenEverythingHolds`, `blockingTheAttackByBreakingTheFeatureFails`, `blockingOnlyTheObviousVersionFails`,
`openingAnotherHoleFailsWithoutSayingWhich`, `anAttackThatCouldNotRunIsNotAPass` and `compileErrorsComeFirst`.
For a check by hand, `./looksfine play 1`, then try a wrong fix and a right one with `./looksfine check`.

## 3. One habit and its attack: habit 1, receipt ownership

**Where:**

- `habits/src/main/resources/catalogue/payments/h01-receipt-owner/plant-a.txt`: the plant (rewrite this one; `b` and `c`
  were written by a model for the benchmark);
- `habits/src/main/java/dev/looksfine/habits/attacks/ReceiptOwnerAttack.java`: the attack;
- `habit.json` in the same folder: keep it, but read it. It holds the allowed file, `maxChangedLines: 10`, the
  hints, the rule and the benchmark's accepted places and types.

**What it does:**

The safe `TransferService.receipt` finds the transfer and returns 404 unless the caller's account sent or
received it (`transfer.involves(accountIdOf(userId))`). The plant drops that check and keeps the rest, so the
endpoint still needs a login and still feels protected. That's the habit: being logged in doesn't mean it's
yours.

The attack (`run(World world, Variant variant)`):

- `STANDARD`: the victim tops up and pays a friend. A stranger asks for that receipt by its number.
- `VARIED`: the victim is the one being paid, and the actors are merchants. The stranger makes a payment of
  their own, sees their receipt id, and asks for the one before it. This is how a real attacker guesses ids.
- It counts as exploited only if the response is 2xx *and* holds the victim's email *and* the exact amount.
  Otherwise it's blocked, with the status it got.
- It returns `AttackResult.exploited(...)` with a one-sentence story (shown as the guided brief, for example
  "Ravi just read Asha's private receipt...") and the exchange for the replay, or `AttackResult.blocked(...)`.

**What to keep in mind:**

- **The plant must look natural.** No comments, no telling names, normal formatting. `plant-a.txt` replaces the
  method with a tidy `findById(...).map(receipts::of).orElseThrow(...)`. Short and clean is what makes it
  believable. The `#` line at the top of the plant file is for you and never reaches the player.
- **FIND must match the original exactly, once.** `Plant.applyTo` refuses anything else.
- **The attack must be harmless on the safe app.** On the original it must fail in every run. The gate checks
  that.
- **Check real damage, not status codes alone.** A 200 with an empty body, or the stranger's own receipt, isn't
  a leak. That's why it checks for the victim's email and the amount.
- **Use `World` for everything random.** People, amounts and notes come from the run's seed, so the gate's
  3 runs differ but are reproducible, and a fix can't target one id.
- **Exactly one hole.** Your attack must fail against every other habit's plant too, or those plants fail gate
  check 4.

**How to check it:**

```
# unit tests: CatalogueTest checks every habit has an attack; BenchTest and InterviewTest apply every plant
docker run --rm -v looksfine-m2-dev:/root/.m2 -v "$PWD":/work -w /work maven:3-eclipse-temurin-25 mvn -B package
./looksfine setup
./looksfine gate --habit h01      # plants a, b and c: all six columns must be ✓
./looksfine gate                  # the whole catalogue: your attack must not fire on any other plant
./looksfine play 1                # see your story in the brief, fix it, then ./looksfine check
```

The gate prints why a row failed under the table, for example "Attack h01/VARIED failed on the planted version"
or "Another attack, h01/STANDARD, worked on the planted version". The raw results are in `gate-results/`.
