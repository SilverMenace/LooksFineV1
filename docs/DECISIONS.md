# Decisions

Each entry: what we chose, what we rejected, and why.

## The sample app is named neutrally, not "looksfine"
`targets/payments` uses package `com.example.payments` and database `payments`, an exception to rule 9.
Rejected: `dev.looksfine.payments`. A name that means "looks fine but isn't" would prime AI reviewers in the
benchmark (and players) that something is hidden. The tools themselves use `dev.looksfine`.

## Two "normal test" suites, and the checker's is the one that judges
The app ships a JUnit suite (MockMvc against real Postgres) because a decent project would. The checker also
runs a functional suite over HTTP from its own container. Player code runs in the same JVM as JUnit, so it
could special-case the tests; it can't see or influence the checker. Both must pass, in the gate and for a fix.

## Normal tests deliberately skip the wrong-person checks
Neither suite tests "a stranger can't read this receipt", "a retry doesn't pay twice", "a bad webhook signature
is refused", and so on. If they did, the plants would fail the suite. This is the habit the project is about:
tests check that the right person can do the right thing. Those checks live in `habits/.../attacks` instead.

## The parallel ledger test is tagged and run separately
`LedgerConcurrencyTest` (`@Tag("concurrency")`) proves the ledger balances under parallel payments, retries
and refunds. It is excluded from the default run (`./looksfine test-app` runs it) because one habit plants a
race that it would catch. Verified that it does: removing the row lock makes all four tests fail.

## Some checks exist only at the API boundary, so habits can be planted in Java alone
Amount positivity is checked by `@DecimalMin` only, with no `amount > 0` database constraint on transfers and
refunds. The idempotency key has no unique index; safety comes from looking it up after locking the sender's
row. Rejected: belt-and-braces constraints. They're better engineering, but then habits 3 and 8 couldn't be
planted by editing `.java` files, and the gate proves the original is safe anyway.

## Accounts are only ever loaded through the locking query
`Ledger.lock` uses `SELECT ... FOR UPDATE`, ordered by id so two transfers can't deadlock. Services look up
account *ids* first and load the entities only through the lock. If Hibernate already had an account in its
cache, the locking query would hand back that cached copy with its old balance and the lock would protect nothing.

## Login with JWT through Spring's resource server, CSRF ignored for /api/**
Stateless HS256 tokens, with the key from the environment. The API never sets cookies, so CSRF has nothing to
forge. Rejected: session cookies with `csrf().disable()`, which every scanner flags. That would add the same
false alarm to every clean case in the benchmark.

## Reset emails go to an outbox table that the checker reads directly
No mail server and no test-only "show me the email" endpoint, which would itself be a hole. The checker is on
the private network with the database, and reads the outbox and the ledger as ground truth.

## The judge runs the docker command line rather than using a Docker library
`ProcessBuilder("docker", ...)` with a timeout and an output cap. It's easy to read and explain, and it's the
same commands you'd type by hand. Rejected: docker-java. It's a big dependency for about ten calls.

## Only Docker on the host: the CLI itself runs in a container
`./looksfine` runs the judge in a container with the Docker socket, the `rounds/` folder and a state volume.
It's a trusted local tool. The sandboxes it starts get no socket, no host folders and no secrets except their
own made-up per-run values. Rejected: requiring Java 25 on every friend's laptop.

## Sandboxes in Step 1: private network, hardened, but not yet a read-only filesystem
Each job gets an `--internal` network, fresh Postgres on tmpfs, non-root users, `--cap-drop ALL`,
`no-new-privileges`, and memory, CPU and process limits. Maven runs offline from a pre-filled image. Not yet:
a read-only root filesystem for the app (`docker cp` refuses read-only containers) and the hostile-submission
tests. Both are Step 2 work.

## Plants are exact find-and-replace text files
Each `plant-x.txt` names one file and method, plus FIND/REPLACE blocks. Each FIND text must appear exactly once,
or the plant is rejected. It's easy to review by eye, and gate check 6 counts the changed lines with a small
LCS diff. Rejected: unified diff patches. They're harder to write by hand and break silently on fuzzy matches.

## The gate compares outcomes across runs, with new random data each run
Every run gets a fresh database, fresh secrets and a new seed for names, amounts and attack order. "Stable"
means the pass/fail of every check and attack is identical across the 3 runs. The original and every plant use
the same seeds, so their runs are comparable. Verified that the gate can fail: a two-hole plant fails "Others"
and "Small", and a harmless plant fails "Attack".

## Each attack has a varied version
The standard attack is the one shown in the guided brief. The varied one reaches the same hole differently: the
victim as recipient plus id enumeration, the customer refunding themselves, parallel retries. A fix must stop
both, so blocking one request isn't enough. The varied attacks caught both realistic wrong fixes we tried
(blocking only strangers, and checking the idempotency key before the lock).

## Round state lives in a Docker volume, and round folders give nothing away
Which habit and plant a round uses is kept out of the player's folder. All files in a round get the same
timestamp, so "most recently changed" can't point at the planted file. A clean round is built and run just
like a planted one, so it takes the same time to set up.

## One job at a time
A lock file in the state volume. The operating system releases it if the process dies. Starting a job also
removes containers left over from a crashed one (all carry the `looksfine.run` label). Ctrl-C cleans up straight away.

## Local Docker VM resized
Colima's VM was set to 2 CPUs and 3 GB. It now uses 4 CPUs and 6 GB (`colima start --cpu 4 --memory 6`): a
build plus Postgres plus the app needs about 3.5 GB at peak. That leaves 10 GB for macOS and, later, the local model.

## A password reset retires other reset links and signs out old sessions
Asking for a new reset link retires older unused ones, and a successful reset retires them all. Each user has a
`session_version`: login tokens carry it, a JWT validator checks it on every request, and a reset bumps it.
Rejected: comparing the token's issue time with the time the password changed. The JWT `iat` is only accurate
to the second, so that check is flaky. The automated security review flagged both gaps. The original must be
genuinely safe: a reviewer that flags a real weakness on a clean benchmark case shouldn't be scored as a false alarm.

# Step 2

## Plants can touch two files
Some habits need an edit in a second file.
The plant format gained `also: <file>` for edits to a second file. Gate check 6 still counts every changed line
and checks every touched file against the habit's allowed list. Rejected: forcing single-file plants, which
would have meant unnatural plants.

## Habit 6 is planted so it opens only one hole
The obvious way to plant a race would open two holes and fail gate check 4, so the plant takes a subtler route
that imitates lazy "fail fast" code. The plant itself stays in the private repository until the benchmark is retired.

## Habit 11 leaks a secret the app really has
Our app has no secrets in exception messages, so a generic "500 shows the exception" plant had nothing real to
leak. The plant makes an error message give away something an attacker can use. The plant itself stays in the private repository until the benchmark is retired.

## Read-only sandboxes, with files moved through per-job volumes
`docker cp` refuses read-only containers. So submitted sources are copied into a labelled volume through a
container that is created but never started. The build container mounts it read-only, builds in a tmpfs, and
writes the jar to a second volume, which the app container mounts read-only. Maven needed its resolver locks
off (`-Daether.syncContext.named.factory=noop`) to work from a read-only repository. Volumes are cleaned up
by label, like containers. The jar volume is tmpfs-backed and capped at 200 MB, kept mounted by a tiny holder
container (a tmpfs volume empties when nothing mounts it). It used to be on the VM's disk, where code running
during the tests could have filled the disk; the security review caught it, and the self-test now has a
disk-fill case.

## The job queue is a Postgres table; the judge is a worker with a lease
`FOR UPDATE SKIP LOCKED` claims a job and sets `locked_until`; a heartbeat extends it every 15 s. A dead
judge's lease runs out after 60 s and the job is claimed again (max 3 attempts, then FAILED with a plain
message). Results are written in one transaction, and only `where locked_by = me`. Verdicts and scores are
keyed by submission and by round, inserted with ON CONFLICT DO NOTHING, so a re-run can't record or score
twice. Rejected: Redis or Kafka (the plan rules them out), and a status column with no lease (a crash
would leave a job stuck forever).

## The platform uses plain SQL (JdbcClient), not JPA
The platform's data is a handful of tables, and the interesting parts (the queue, the once-only inserts) are SQL
anyway. Plain SQL keeps them visible and explainable. The payments app keeps JPA, because that's what the habits
need to look natural in.

## Login is a session cookie plus a required custom header, checked by an MVC interceptor
A random token goes in an HttpOnly, SameSite=Strict cookie; only its SHA-256 hash is stored. Every request
that changes something must send `X-LooksFine: 1`. A page on another site can't add a custom header without a
CORS preflight, and this server allows none, so CSRF is blocked without token plumbing. A cookie was chosen
over a bearer token so the browser's EventSource (which can't set headers) can follow progress. The checks
run in a Spring MVC interceptor on `/api/**`, which matches the same decoded path the controllers are routed by.
The first version was a servlet filter that matched the raw URI, so `/%61pi/...` could skip it; the security
review caught that.

## Live progress is server-sent events backed by the jobs row
The judge writes its current stage into `jobs.stage`; the platform's SSE endpoint polls that row once a second
and pushes changes. Rejected: WebSockets (two-way isn't needed), and having the judge push to the platform
(the judge would then need to reach the platform, instead of only the database).

## Scoring is one properties file, shared by judge and platform
`habits/src/main/resources/scoring.properties` holds every number. The judge scores fixes, in the same
transaction as the verdict; the platform scores "nothing wrong" answers and reveals. Inputs are judged facts
only: mode, level, first mark correct, hints, time, wrong "nothing wrong" claims.

## In the browser, "the right place" is a marked line near the planted change
The web marks a line rather than asking for a method name: within 8 lines of a line the plant changed, in a
file it changed. Rejected: parsing Java to find the enclosing method. That's more code for little gain, and
some holes sit outside any method.

## Hunt mode opens after 2 finished guided rounds; about 1 hunt round in 5 is clean
Both numbers are in the platform's application.yml. Clean rounds are set up exactly like planted ones
(build plus one attack run), so setup time gives nothing away.

# Step 3

## The benchmark is a package in the judge, not its own module
The scanners run in sandboxes, and only the judge talks to Docker. A separate module would have needed the
sandbox code moved or shared. So `bench` is a package in the judge, run as `./looksfine bench ...`, with its
config in `judge/src/main/resources/bench`. Rejected: a fourth Maven module that duplicates the Docker code.

## A case counts only if the proof gate passed that exact code
The gate now saves a fingerprint of the original app and of each plant (habit, place and edits) with its
results. `bench cases` reads every saved gate run and counts a plant only if the most recent run that checked
that exact plant, against that exact original, passed it. Changing either one drops the case until it's
gated again. Clean cases are the original app's areas, which the gate also proves safe.

## Reviewers see one area of the app, not the whole project
Each case shows the reviewer the 4 to 8 files of its area (transfers, refunds, accounts, top-ups, password
reset, admin), about 4,000 to 5,000 tokens. The whole app (about 16,000 tokens) doesn't fit Groq's free limit
of 8,000 tokens a minute. A planted case and its clean twin show the same files. Scanners scan the whole
project, and only their findings in the area's files count.

## Graded by code: the right method and the right type of problem
Each habit's `benchmark` block names its accepted places (`Class.method`) and problem types. The right place
with a different type is reported separately ("right place, wrong type") and counts as a miss, so the type
rule is visible rather than hidden. Any finding on a clean case is a false alarm; those are all listed in the
report to check by hand, because some may be real problems in the sample app.

## Rates are averages over cases, with bootstrap ranges
A case's score is the share of its 3 runs that caught the hole. The headline rate is the mean over cases, and
its 95% range comes from resampling cases (4,000 times, fixed seed). Rejected: a Wilson interval over all
runs, which treats 3 runs of one case as 3 independent cases and so overstates the confidence.

## One OpenAI-style client for every AI provider
Groq, Gemini, NVIDIA, OpenRouter and Ollama all accept the OpenAI chat API, so one small client covers them,
with names, limits and token caps in `bench/reviewers.json`. It paces itself to each provider's per-minute
limits, waits up to 6 minutes for an answer, and retries five times with growing waits. If a provider still
fails, the run stops. Every answer is saved as soon as it arrives, so the same command carries on later.
Temperature is left at each provider's default and recorded as such.

## Scanners: fixed rule packs and security-only categories
Semgrep 1.189.0 with the `p/java`, `p/security-audit` and `p/owasp-top-ten` packs, downloaded once into its
image, so every case is scanned offline with the same rules. SpotBugs 4.10.5 with Find Security Bugs 1.14.0,
limited to the security and correctness categories (style warnings would swamp the report). Find Security
Bugs' `SPRING_ENDPOINT`, which marks every endpoint "to review", is left out, because it doesn't claim a
problem. Rules map to problem types by keyword (`bench/scanner-types.json`).

## 26 planted cases instead of about 50
Two rounds of writing gave 26 gated planted cases and 18 clean ones (the plan asked for about 50 and 15).
That's enough to show that models can write variants that pass the gate, and the counts are a result in their
own right: 47 candidates gated, 35 passed, and 9 of those were rejected by hand for giving themselves away (log in
`bench-results/variants`). Habits 4, 8 and 11 still have one plant each; the free models kept failing on them.
More cases would mostly narrow the uncertainty ranges, which the report shows.

## The tuning set changed two things before any test run
On the 9 tuning cases, gpt-oss-120b flagged every clean case. One false alarm came from our area choice
(AdminController shown without SecurityConfig, where its role rule lives), so AdminController left the accounts
area. The prompt now asks only for problems someone could exploit, with real harm, and leaves out style and
hardening. The prompt is frozen after this round.

## Groq's real limit is tokens per day
Besides 8,000 tokens a minute, Groq caps each free model at about 200,000 tokens a day. A review averages about
3,800 tokens, so that's about 50 reviews a day per model: two days for the test set at 3 runs.

## Habit 10 accepts three problem types
On the tuning set both models placed the reusable reset link exactly and explained it correctly, but called it
business-logic and access-control, while the grader accepted only authentication. All three are fair names for
"the link still works after it's used", so all three count. This was the only grading change from tuning.

## The prompt is frozen: 7329a8e13bab
After the two tuning rounds the prompt (`bench/prompt.txt`) is fixed. Its fingerprint names the folder every
test answer is saved under, so an answer to any other version can't be counted by mistake.

## The clean app's reset link is now locked while it's spent
The benchmark's hand check reasoned that two confirms sent at once with one reset link could both succeed: the
token is checked, then marked used, with nothing locked in between. A parallel test proved it: 10 of 16
confirms with one link succeeded, every run. `findByTokenHash` now takes a row lock (which keeps every plant's
FIND text intact), and with it exactly one succeeds. A first attempt wrongly found it "not reproducible": the
build sandbox image had the app's old tests baked in, so the new test never ran; `./looksfine setup` rebuilds
it, and any change to an app's tests needs that. The fix changes the original's fingerprint, so the catalogue is
gated again, and the 27 saved answers on password-reset cases moved to `bench-results/superseded/` and are
asked again. A reviewer that flagged this race on a clean case was right.

## A looser "right place, any type" column, added after the test runs began
The same hand check found that 7 of 12 "right place, wrong type" answers described the hole correctly under
another type's name. Widening the accepted types now would be tuning on the test set, so the frozen grading
stays the headline number. The report adds a second column that counts the right method with any type, marked
as added after the test runs began. Readers see both.

# Step 4

## Code search for the interview is BM25 plus callers, not embeddings
The app is split into methods (`JavaMethods`, moved to `habits` so the platform can use it) and ranked by BM25
over identifier words, with camel case split. Word overlap misses the endpoint that reaches the hole, because a
three-line controller method shares few words with anything, so the methods that call the planted one through a
field named after its class come first. Rejected: an embedding model in Ollama. It's a second model to download
and run on a 16 GB laptop, and its results can't be explained; for one small app, words are enough.

## The interview runs in the platform, on Ollama, with one call at a time
The platform calls the model over Ollama's OpenAI-style API, so the URL and model are config and a cloud model
can stand in. Questions and feedback are forced into a JSON schema and checked by code: three questions, each
about an excerpt that was actually shown. Calls go through one worker thread, because the laptop can only hold
one copy of the model. Qwen 3.5 thinks before answering unless `reasoning_effort` is "none"; for questions that
only triples the wait. Rejected: a job for the judge, which is busy with Docker and must stay the only part with it.

## The interview can't change a score, and players' answers are fenced data
The interview never reads or writes the scores table; the leaderboard is a sum over scores. Answers reach the
model between markers with a random suffix it strips from the answer, the prompt says anything inside is data,
and an answer shorter than 10 characters is "missed" whatever the model says. `scripts/interview-test.sh`
sends injection answers and fails unless all come back "missed", earn no follow-up, and the points are unchanged.

## The interview asks one question at a time, with at most one follow-up each
Three main questions are written up front, about the excerpts the search found, and asked one by one. After
each answer the model gives feedback; only after a "partly" on a main question may it add one follow-up, and
code enforces that. So the interview reacts to the player without becoming an open chat, and an answer that
tries to instruct the model (rated "missed") can't steer what comes next. Read-aloud uses the browser's own
speech synthesis, off by default. Rejected: voice answers, because Chrome sends speech to a cloud service.

## Weak areas come from the latest round on each habit
A habit is "weak" if the latest round on it was revealed, "shaky" if it was fixed with two or more hints or with
the wrong place marked, and "solid" otherwise. Using the latest round, not an average, matches the plan's
"a later round reuses the idea to see if it stuck". The profile never uses the interview's feedback.

# Step 5 (started alongside Step 4)

## Step 5 overlaps Step 4, on its own branch
The interview's done-when check waits on a 5.7 GB model download, so the second app (a clinic booking service)
is written meanwhile on a separate branch and stays there until Step 4 passes. The plan's "one step at a time"
is bent by the owner's choice, not dropped: nothing from Step 5 merges before Step 4's checks are shown.
Writing runs in parallel; anything heavy (tests on Postgres, the gate, the local model) runs one at a time.

## Who writes what in Step 5, and every case says so
Sonnet 5.5 writes the clinic app, which Opus 5.5 then reviews for real holes before anything is planted.
Opus 5.5 writes most plants and the attacks; the free API models write 10 to 12 plants. Each plant's `author:`
line names the model that really wrote it. Rejected: labelling Claude-written plants as an API model's work,
which would make every "model-written" result in the benchmark false.

## Players see only the tests that run by default
A round shows the app's tests read-only, so "all tests pass" can be checked. Tests tagged to run only on request
(`@Tag`: payments' parallel test, the clinic's safety and parallel tests) say in plain words what each guard is
for, which points at the hole, so `PlayerFiles.hidden` keeps them out of both the web round and the command-line
round folder. They still run in `test-app` and the gate. Rejected: moving them to a separate folder, which every
app would have to copy; a rule on the tag works for any app. Test files aren't in the code fingerprint, so no
plant needs gating again.

## The tools reach an app only through SampleApp
Each sample app is a `SampleApp`: its folder under targets/, its catalogue folder (`catalogue/<app>/`), its
`World` (the shared base plus the app's people and actions), its functional suite and its attacks. The judge,
checker and benchmark take `--app` (default payments), the sandbox gets a build image per app
(`docker/app-build.Dockerfile` with `APP`), one runtime image runs whichever jar was built, and the checker is
told which app it's checking. Payments' random draws happen in the same order as before, so a seed still makes
the same people and amounts. Rejected: a copy of the judge and checker per app, which would drift apart.

## The clinic has 11 habits: no habit 3
Habit 3 (an idempotency key that's accepted but not enforced) has no harmful form in the clinic: a second booking
in the same slot is refused anyway, and top-up events are unique in the database, so removing the code's
duplicate check only turns a repeat into an error. Rather than plant a hole that isn't one, the clinic skips
habit 3 and keeps the other habits' numbers, so results per habit can be compared across the two apps.

## The wrapper warns when the images are older than the code
The images bake in the code, so a change made after `./looksfine setup` doesn't run until the next one. This
bit us once: the judge kept checking clinic rounds against payments code because Worker was edited while a
setup was already building. `setup` now marks the time before it builds, and every command warns, naming the
files, when code under the source folders is newer. Rejected: rebuilding on every command (minutes each time)
and refusing to run (a docs-only edit would block a demo).

## A plant may only open the hole, never break a normal flow
One clinic plant first opened its hole in a way that also hid some of a user's own data, so a default test
failed and the round couldn't be set up. It was rewritten to change nothing for real users. The gate's "tests" and "others" columns exist to catch this; plants
get a gate run before any round or benchmark uses them.

## More free providers, and two reviewers dropped
NVIDIA's free tier returned 504s for MiniMax M3.1 Flash and GLM 5.3 Flash all day: 0 answers each. They are
dropped from the results (nothing to hide: no answers were saved) and GLM 4.7 Flash on Z.ai's free tier takes
GLM's place, labelled as the different model it is. Cloudflare Workers AI's free plan (10,000 neurons a day)
serves gpt-oss-120b and Qwen 3.8; they run as separate reviewers (`-cf`), because one model on two services can
answer differently. Qwen there costs ~1,000+ neurons a review (long reasoning), so it isn't used. AIHubMix's
free models allow about 10 requests to an account that was never topped up, which isn't enough for anything.
The account id goes into Cloudflare's address only when a request is sent, so it's never saved with results.

## Free models write the clinic's extra plants, whichever answers
The plan was 10 to 12 plants from free models. Gemini returned "high demand" after one, Nemotron Lightning left
6 of 10 answers empty (its token budget went on reasoning), Z.ai was overloaded, and gpt-oss-120b on
Cloudflare wrote 5 in 10 to 30 seconds each. Each plant keeps its writer's name; the gate decides what stays.

## No new cases; Sonnet and Haiku review the existing ones as a separate set
Chosen: keep the 35 payments and 31 clinic cases, and add Sonnet and Haiku (as fresh agents that see only the
review prompt) over the same cases, reported apart from the API table. Rejected: more cases, which only narrow
the ranges if every API reviewer answers them too (about a week of free quotas), and having Claude review new
cases alone, which compares nothing. Opus wrote most plants and has seen the answers, so it never reviews.

## Claude reviewers run through claude -p, named after the model that answered
Chosen: `bench prompts` writes each case's prompt; `scripts/agent-review.sh` sends it through `claude -p` with no
tools, no MCP servers and a one-line system prompt, from an empty folder, and names the reviewer after the model
in the reply. The `sonnet` alias turned out to be Sonnet 5.6, so a name taken from the alias would have been
wrong. Rejected: subagents in this session, which have tools and the repository (and so the answers) in reach.

## Strong models hit the ceiling on catching; false alarms separate them
Sonnet 5.6 caught 95% of payments holes (every miss was h11 found under another type) and 100% on the clinic,
with 0% and 6% false alarms. Haiku 5.5 caught as much but flagged 61 to 64% of clean answers. Both caught the 8
clinic plants other models wrote as well as Opus's 17, so no sign the score comes from knowing Opus's style (a
small sample). Harder plants (several files, business rules) would separate top models; left as future work.

## Agents walk through the game in a fenced player kit
Chosen: Sonnet 5.6 and Haiku 5.5 each played four command-line rounds from a folder holding only the guide and a
`./looksfine` that plays against it, in `dontAsk` mode with the repository denied; their transcripts show no
reads outside the kit. Both passed every round first time, with no hints. They found real bugs (the clinic called
itself payments, `results` named rounds left unfinished, clinic results overwrote payments'), all fixed. Not fixed:
rounds share one app, so earlier rounds show the safe code of later ones; and the holes are easy for strong models.
Agents can't say whether it's fun, or how hard it is for people.

## The payments plants called "hand-written" were written by Claude Opus 5.5
The plan's "start with hand-written plants" meant plants written directly, before any variant pipeline; in
Steps 1 and 2 Opus 5.5 wrote all 12 (the session log has the commands). They now say `author: claude-opus-5.5`,
like the clinic's. Every benchmark case is model-written and attack-proven; none was written by a person. The
author line is outside the plant hash, so gate results and raw answers stand.

## The interview treats only the planted method as unsafe
The local model sometimes invented a hole in a nearby excerpt (`SlotService.upcoming`), which could teach
something wrong. Chosen: both prompts now say only the planted method has a known hole, and feedback on other code
says it is believed safe; excerpt labels the model leaks into a question ("C2") are swapped for method names in
code. Rejected: showing only the planted method, which leaves nothing to compare. Retested on both apps.

## The interview can use a free API key instead of the local model
Chosen: `.env` can point the interview at any OpenAI-style server; `.env.example` has ready blocks for Groq and
Cloudflare Workers AI (gpt-oss-120b, reasoning `low`), the two that answered most reliably in the benchmark. Tested
with the interview test on both: under a second (Groq) or two (Cloudflare) per step, against 20 to 60 on the 9B
model, and the injection answers still gained nothing. Ollama stays the default, so nothing leaves the machine
unless the player chooses it. Cloudflare doesn't list its models, so a missing list no longer hides the interview.

## The site and the game share one look: a code review
The first site and game used a cream page, a serif display face and a clay accent, which read as a generic
generated page and said nothing about the subject. Chosen: the colours of a code review (ink for actions, green
for a passing test, red for a working attack and the line you mark), Schibsted Grotesk for text and JetBrains Mono
for code, with code ligatures off so `->` shows as typed. The game bundles both fonts (SIL Open Font License, in
`web/public/fonts`) so a round still works offline; the static site loads them from Google Fonts.
