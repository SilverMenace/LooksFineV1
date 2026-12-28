# LooksFine player guide

Find the security holes in code that passes its tests.

You get a small app: a payments service (fake money) or a clinic booking service. It builds, and every test passes. But something in it lets the wrong person do something they shouldn't. Your job: **find** the risky code, **say** what an attacker could do with it, and **fix** it. Then LooksFine runs real attacks against your fix, and checks that the app still works.

Expect to miss things at first. That's the point: code that runs fine isn't the same as code that's safe.

## Before you start (once, about 10 minutes)

1. Install Docker. On a Mac: Docker Desktop, or Colima (`brew install colima docker`, then `colima start --cpu 4 --memory 6`). Give Docker at least 6 GB of memory.
2. Get the code and build it (needs internet this one time):
   ```
   git clone <the repo link you were sent> looksfine
   cd looksfine
   ./looksfine setup
   ```
3. **Please don't open `targets/`, `habits/` or `docs/ANSWERS.md`.** They contain the answers. Everything you need ends up in the `rounds/` folder.

You don't need Java installed. Any editor works. Open the round's `payments` folder in VS Code, IntelliJ, or whatever you like.

## Playing in the browser (Step 2)

```
./looksfine up        # then open http://localhost:8080
```

Make an account and pick a guided round. Read the code in the editor, put the cursor on the risky line and press
**Alt M** to mark it. Fix the code, say what an attacker could do, and press **Check my fix** (Cmd/Ctrl+Enter).
You'll watch the judge build, test and attack your fix live. When it passes, the result page shows what was wrong,
the original code next to yours, and a replay of the real attack before and after. Hunt mode opens after two
guided rounds. `./looksfine down` stops everything; your rounds are kept.

## Playing on the command line: three rounds, in this order

| Round | Command | What it's like |
|---|---|---|
| 1 | `./looksfine play 1` | **Guided.** You're shown what an attacker already did. Find out how. |
| 2 | `./looksfine play 2 --hunt` | **Hunt.** No clues. There may be a hole, or not. |
| 3 | `./looksfine play 3` | **Guided** again, with a different kind of mistake. |

Each `play` takes a minute or two to set up, then shows a short brief. Your clock starts when the brief appears.

**During a round:**

| Command | What it does |
|---|---|
| `./looksfine hint` | A hint. There are three, each more specific: the feature, then the file, then the method and the question to ask about it. |
| `./looksfine check` | Asks which file and method has the risky code and what an attacker could do. Then it builds your fix and attacks it (1 to 2 minutes). To skip the questions: `./looksfine check --file TransferService.java --method receipt --why "what an attacker could do"`. |
| `./looksfine check --nothing-wrong` | Hunt mode only: you believe there is no hole. |
| `./looksfine status` | Round, time so far, hints used. |
| `./looksfine reveal` | Give up and see the answer. No shame in it; it ends the round. |

**The second app.** Add `--app clinic` to play the clinic booking service instead: `./looksfine play 1 --app clinic`.
Each app keeps its own current round, so add `--app clinic` to that round's `hint`, `check`, `status`, `reveal` and
`results` as well. The code is then in `rounds/round-N/clinic`. Round numbers count on across both apps, so
your first clinic round may be round 4.

**What you write.** Your answer to "what could an attacker do" is kept in your results but not scored. In the
browser, an optional interview afterwards asks three questions about the hole and gives feedback; it doesn't
change your points either.

**What counts as a fix.** Your change must compile, the project's tests must still pass, every feature must still work for the people who should use it, and the attack must fail, including a slightly different version of it you won't see beforehand. Blocking everyone isn't a fix: "Your fix blocked the attack, but refunds stopped working" is a common first result.

**Rules.** Change only existing `.java` files under `rounds/round-N/<app>/src/main/java`. New files, deleted files, and changes to tests or config are refused or ignored. Your code is built and attacked inside throwaway containers with no internet.

When you pass, you'll see what was wrong, the original code next to the one you were given, and a replay of the real attack before and after your fix.

## When you're done

```
./looksfine results
```

This saves `rounds/results.md` and `rounds/results.json`. If you played the clinic, also run `./looksfine results --app clinic`, which saves `rounds/results-clinic.md` and `.json`. Send both back, plus a line or two on where you got stuck or what confused you. Thank you!

## If something goes wrong

- "Docker isn't running": start Docker Desktop or `colima start`, and try again.
- A command seems stuck for more than 10 minutes: press Ctrl-C, run `./looksfine cleanup`, and try again.
- "Another LooksFine job is running": only one check runs at a time. Wait for the other one.
