package dev.looksfine.judge;

import dev.looksfine.habits.source.PlayerFiles;
import dev.looksfine.habits.source.SourceTree;
import dev.looksfine.habits.source.LineDiff;

import dev.looksfine.habits.Catalogue;
import dev.looksfine.habits.Habit;
import dev.looksfine.habits.Hints;
import dev.looksfine.habits.Plant;
import dev.looksfine.habits.attacks.Attack;
import dev.looksfine.habits.attacks.AttackResult;
import dev.looksfine.habits.apps.SampleApp;
import dev.looksfine.habits.kit.Exchange;
import dev.looksfine.judge.GameState.Attempt;
import dev.looksfine.judge.GameState.Round;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** The command-line game: play a round, ask for hints, check a fix, see the answer. */
final class Game {

    private final Docker docker;
    private final SampleApp<?> app;
    private final Catalogue catalogue;
    private final Path originalProject;
    private final Path roundsDir;
    private final Path stateFile;
    private final Prompt prompt;
    private final PrintStream out;
    private final SecureRandom random = new SecureRandom();

    Game(Docker docker, SampleApp<?> app, Path originalProject, Path roundsDir, Path stateFile, Prompt prompt,
            PrintStream out) {
        this.docker = docker;
        this.app = app;
        this.catalogue = app.catalogue();
        this.originalProject = originalProject;
        this.roundsDir = roundsDir;
        this.stateFile = stateFile;
        this.prompt = prompt;
        this.out = out;
    }

    // ---------------------------------------------------------------- play

    int play(Integer habitNumber, boolean hunt, boolean clean) {
        if (clean && !hunt) {
            out.println("Clean rounds only exist in hunt mode. Use: ./looksfine play --hunt --clean");
            return 2;
        }
        Habit habit = null;
        Plant plant = null;
        if (!clean) {
            if (habitNumber == null) {
                out.println("Which challenge? For example: ./looksfine play 1");
                return 2;
            }
            habit = catalogue.habitNumber(habitNumber).orElse(null);
            if (habit == null || catalogue.plantsOf(habit.id()).isEmpty()) {
                out.println("There's no challenge " + habitNumber + " yet. Available: "
                        + catalogue.habits().stream().map(h -> String.valueOf(h.number())).toList());
                return 2;
            }
            List<Plant> plants = catalogue.plantsOf(habit.id());
            plant = plants.get(random.nextInt(plants.size()));
        }

        GameState state = GameState.load(stateFile);
        Round open = state.current();
        if (open != null && !open.finished()) {
            out.println("Round " + open.number + " was still open. Leaving it unfinished and starting a new one.");
            open.finishedAt = Instant.now();
            open.outcome = "abandoned";
        }

        int number = state.rounds.size() + 1;
        while (Files.exists(roundsDir.resolve("round-" + number))) {
            number++;
        }
        SourceTree original = SourceTree.load(originalProject);
        SourceTree tree = clean ? original : original.withPlant(plant);

        out.println("Setting up round " + number + ". This takes a minute or two: building the app and running it once.");
        Sandbox.removeLeftovers(docker);
        String story;
        List<Exchange> evidence;
        try (Sandbox sandbox = Sandbox.open(docker, app.id())) {
            BuildResult build = sandbox.build(tree);
            if (!build.ok()) {
                out.println("Setting up the round failed while building the app. This is a LooksFine bug, not you:");
                build.problems().forEach(problem -> out.println("  " + problem));
                return 1;
            }
            // A clean round runs an attack too, so setting it up takes just as long as a planted one.
            String habitToRun = clean ? app.attackedHabits().get(random.nextInt(app.attackedHabits().size())) : habit.id();
            Sandbox.RunOutcome run = sandbox.check(build.artifact(), random.nextLong(), "attack:" + habitToRun);
            AttackResult standard = run.report().attacks().stream()
                    .filter(attack -> attack.variant() == Attack.Variant.STANDARD).findFirst().orElse(null);
            if (!clean && (standard == null || !standard.exploited())) {
                out.println("Setting up the round failed: the planted attack didn't work. This is a LooksFine bug, not you.");
                return 1;
            }
            story = clean ? null : standard.story();
            evidence = clean ? List.of() : standard.evidence();
        }

        Path folder = roundsDir.resolve("round-" + number);
        writeWorkspace(folder.resolve(app.id()), tree);

        Round round = new Round();
        round.number = number;
        round.mode = hunt ? "hunt" : "guided";
        round.habitId = clean ? null : habit.id();
        round.plantId = clean ? null : plant.id();
        round.folder = "rounds/round-" + number;
        round.story = story;
        round.plantedEvidence = new ArrayList<>(evidence);
        String brief = hunt ? huntBrief(round) : guidedBrief(round);
        writeText(folder.resolve("BRIEF.md"), brief);
        round.startedAt = Instant.now();
        state.rounds.add(round);
        state.currentRound = number;
        state.save(stateFile);

        out.println();
        out.print(brief);
        return 0;
    }

    private String guidedBrief(Round round) {
        return """
                # Round %d · Guided

                Something already went wrong in this %s app:

                > %s

                Nobody gave them special access. They used the app the way it is.

                ## Your job

                1. Find the code that let this happen.
                2. Fix it, without breaking anything else.
                3. Run `./looksfine check`. It asks where the risky code was and what an attacker could do,
                   then builds your fix and runs the real attack against it.

                The code is in `%s/%s`. Change only the `.java` files under `src/main/java`.
                All of the project's tests pass. That's part of the problem.

                Stuck? `./looksfine hint` gives up to three hints, each more specific than the last.
                The clock started when this brief appeared. `./looksfine status` shows it.
                """.formatted(round.number, app.id(), round.story, round.folder, app.id());
    }

    private String huntBrief(Round round) {
        return """
                # Round %d · Hunt

                %s

                There may be a security hole somewhere in it, or there may not. All the tests pass either way.

                ## Your job

                - If you find a hole: fix it, then run `./looksfine check`.
                  It asks where the risky code was and what an attacker could do, then tests your fix.
                - If you're sure there's nothing wrong: `./looksfine check --nothing-wrong`.

                The code is in `%s/%s`. Change only the `.java` files under `src/main/java`.

                Stuck? `./looksfine hint` gives up to three hints. The clock started when this brief appeared.
                """.formatted(round.number, app.overview(), round.folder, app.id());
    }

    private void writeWorkspace(Path project, SourceTree tree) {
        // Every file gets the same timestamp, so "most recently changed" can't point at the planted file.
        FileTime stamp = FileTime.from(Instant.parse("2026-11-02T09:30:00Z"));
        try (Stream<Path> paths = Files.walk(originalProject)) {
            for (Path source : paths.toList()) {
                String relative = originalProject.relativize(source).toString().replace('\\', '/');
                if (relative.isEmpty() || relative.startsWith("target") || relative.startsWith(SourceTree.ROOT)
                        || Files.isDirectory(source)) {
                    continue;
                }
                if (relative.endsWith(".java") && PlayerFiles.hidden(relative, Files.readString(source))) {
                    continue;
                }
                Path target = project.resolve(relative);
                Files.createDirectories(target.getParent());
                Files.copy(source, target);
                Files.setLastModifiedTime(target, stamp);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        tree.writeProject(project, stamp);
    }

    // ---------------------------------------------------------------- hint

    int hint() {
        GameState state = GameState.load(stateFile);
        Round round = openRound(state);
        if (round == null) {
            return 2;
        }
        if (round.hints.size() >= 3) {
            out.println("That was the last hint. If you're stuck, ./looksfine reveal shows the answer and ends the round.");
            return 0;
        }
        String text = hintText(round, round.hints.size());
        round.hints.add(Instant.now());
        state.save(stateFile);
        out.println("Hint " + round.hints.size() + " of 3: " + text);
        return 0;
    }

    private String hintText(Round round, int index) {
        if (round.clean()) {
            String text = Hints.hint(null, null, index);
            return index == 2 ? text + " ./looksfine check --nothing-wrong" : text;
        }
        return Hints.hint(catalogue.habit(round.habitId).orElseThrow(), catalogue.plant(round.plantId).orElseThrow(), index);
    }

    // ---------------------------------------------------------------- check

    int check(boolean nothingWrong, String fileArg, String methodArg, String whyArg) {
        GameState state = GameState.load(stateFile);
        Round round = openRound(state);
        if (round == null) {
            return 2;
        }
        Attempt attempt = new Attempt();
        attempt.at = Instant.now();

        if (nothingWrong) {
            if (round.mode.equals("guided")) {
                out.println("Guided rounds always have a hole: the brief shows what an attacker already did.");
                return 2;
            }
            attempt.claimedHole = false;
            round.attempts.add(attempt);
            if (round.clean()) {
                attempt.passed = true;
                attempt.headline = "Right: there was nothing wrong in this round.";
                finish(round, "clean-correct");
                state.save(stateFile);
                out.println(attempt.headline);
                out.println("About one round in five is clean. Saying \"nothing here\" when it's true is a real skill:");
                out.println("it means you checked instead of guessing.");
                return 0;
            }
            attempt.headline = "There is a hole in this round.";
            state.save(stateFile);
            out.println("Not this time: there is a hole in this round. Keep looking, or try ./looksfine hint.");
            return 1;
        }

        attempt.claimedHole = true;
        Attempt previous = round.attempts.stream().filter(a -> a.claimedHole).reduce((a, b) -> b).orElse(null);
        attempt.file = answer(fileArg, "Which file has the risky code? (e.g. SomethingService.java)",
                previous == null ? null : previous.file);
        attempt.method = answer(methodArg, "Which method in it?", previous == null ? null : previous.method);
        attempt.explanation = answer(whyArg, "In a sentence or two: what could an attacker do with it?",
                previous == null ? null : previous.explanation);
        if (attempt.file == null || attempt.method == null || attempt.explanation == null) {
            out.println("All three answers are needed. Without a terminal, pass them as:");
            out.println("  ./looksfine check --file TheFile.java --method theMethod --why \"what an attacker could do\"");
            return 2;
        }
        Plant plant = round.clean() ? null : catalogue.plant(round.plantId).orElseThrow();
        attempt.placeCorrect = plant != null && sameFile(attempt.file, plant.file()) && sameMethod(attempt.method, plant.method());

        SourceTree original = SourceTree.load(originalProject);
        SourceTree given = round.clean() ? original : original.withPlant(plant);
        SourceTree.Submission submission = SourceTree.submission(workspace(round), original);
        Verdict verdict;
        String attackSummary = null;
        if (!submission.valid()) {
            verdict = Verdict.invalid(submission.problems());
        } else if (submission.tree().changedFrom(given).isEmpty()) {
            round.attempts.add(attempt);
            attempt.headline = "No code changed yet";
            state.save(stateFile);
            out.println("Noted where you think the problem is. You haven't changed any code yet, though:");
            out.println("fix it in " + round.folder + "/" + app.id() + ", then run ./looksfine check again.");
            return 1;
        } else {
            out.println("Checking your fix. This takes a minute or two: build, the project's tests, every feature, then the attacks.");
            Sandbox.removeLeftovers(docker);
            try (Sandbox sandbox = Sandbox.open(docker, app.id())) {
                BuildResult build = sandbox.build(submission.tree());
                if (!build.ok()) {
                    verdict = Verdict.of(round.habitId, build, null);
                } else {
                    Sandbox.RunOutcome run = sandbox.check(build.artifact(), random.nextLong(), "full");
                    verdict = round.clean() ? Verdict.forCleanRound(build, run) : Verdict.of(round.habitId, build, run);
                    attackSummary = run.report().attacks().stream()
                            .filter(a -> a.habitId().equals(round.habitId) && a.variant() == Attack.Variant.STANDARD)
                            .map(AttackResult::story).findFirst().orElse(null);
                }
            }
        }

        attempt.passed = verdict.passed();
        attempt.headline = verdict.headline();
        attempt.evidence = new ArrayList<>(verdict.attackEvidence());
        attempt.attackSummary = attackSummary;
        round.attempts.add(attempt);

        out.println();
        out.println(verdict.passed() ? "✓ " + verdict.headline() : "✗ " + verdict.headline());
        verdict.details().forEach(detail -> out.println("  " + detail));
        if (round.clean() && submission.valid()) {
            finish(round, "clean-false-claim");
            state.save(stateFile);
            out.println();
            out.println("This was a clean round: there was no hole. When everything checks out,");
            out.println("the right answer is ./looksfine check --nothing-wrong. Guessing costs points in the real game.");
            return 1;
        }
        if (verdict.passed()) {
            finish(round, "fixed");
            state.save(stateFile);
            out.println();
            printResult(round, attempt);
            return 0;
        }
        state.save(stateFile);
        out.println();
        out.println("Change your code and run ./looksfine check again. Or ./looksfine hint, or ./looksfine reveal to see the answer.");
        return 1;
    }

    private String answer(String given, String question, String previous) {
        if (given != null && !given.isBlank()) {
            return given.strip();
        }
        return prompt.ask(question, previous);
    }

    // ---------------------------------------------------------------- reveal, status, results

    int reveal() {
        GameState state = GameState.load(stateFile);
        Round round = state.current();
        if (round == null) {
            out.println("No round yet. Start one with ./looksfine play 1");
            return 2;
        }
        if (!round.finished()) {
            if (!prompt.confirm("This ends round " + round.number + " and shows the answer. Go ahead?")) {
                return 0;
            }
            finish(round, "revealed");
            state.save(stateFile);
        }
        if (round.clean()) {
            out.println("Round " + round.number + " was a clean round: there was no hole to find.");
            return 0;
        }
        Attempt lastFix = round.attempts.stream().filter(a -> a.passed && a.claimedHole).reduce((a, b) -> b).orElse(null);
        printResult(round, lastFix);
        return 0;
    }

    int status() {
        GameState state = GameState.load(stateFile);
        Round round = state.current();
        if (round == null) {
            out.println("No round yet. Start one with ./looksfine play 1 (see docs/PLAYER_GUIDE.md).");
            return 0;
        }
        out.println("Round " + round.number + " · " + round.mode + (round.finished() ? " · finished (" + round.outcome + ")" : ""));
        out.println("  Code:     " + round.folder + "/" + app.id());
        out.println("  Time:     " + minutes(round.elapsed()));
        out.println("  Hints:    " + round.hints.size() + " of 3 used");
        out.println("  Attempts: " + round.attempts.size());
        return 0;
    }

    int results() {
        GameState state = GameState.load(stateFile);
        if (state.rounds.isEmpty()) {
            out.println("No rounds played yet.");
            return 0;
        }
        StringBuilder table = new StringBuilder();
        table.append("| Round | Mode | Challenge | Found the place | First guess right | Fixed | Hints | Time | Checks |\n");
        table.append("|---|---|---|---|---|---|---|---|---|\n");
        List<java.util.Map<String, Object>> rows = new ArrayList<>();
        for (Round round : state.rounds) {
            Habit habit = round.habitId == null ? null : catalogue.habit(round.habitId).orElse(null);
            boolean found = round.attempts.stream().anyMatch(a -> a.placeCorrect);
            Attempt firstMark = round.attempts.stream().filter(a -> a.claimedHole).findFirst().orElse(null);
            boolean firstRight = firstMark != null && firstMark.placeCorrect;
            String challenge = habit == null ? "clean round" : habit.number() + ". " + habit.title();
            String fixed = round.clean() ? (round.attempts.stream().anyMatch(a -> a.passed) ? "said nothing wrong ✓" : "✗")
                    : round.attempts.stream().anyMatch(a -> a.passed) ? "yes" : "no";
            table.append("| ").append(round.number).append(" | ").append(round.mode).append(" | ")
                    .append(!round.finished() ? "(in progress)" : "abandoned".equals(round.outcome) ? "(left unfinished)" : challenge).append(" | ")
                    .append(round.clean() ? "n/a" : found ? "yes" : "no").append(" | ")
                    .append(round.clean() ? "n/a" : firstRight ? "yes" : "no").append(" | ")
                    .append(fixed).append(" | ").append(round.hints.size()).append(" | ")
                    .append(minutes(round.elapsed())).append(" | ").append(round.attempts.size()).append(" |\n");
            java.util.Map<String, Object> row = new java.util.LinkedHashMap<>();
            row.put("round", round.number);
            row.put("mode", round.mode);
            row.put("habit", round.habitId);
            row.put("plant", round.plantId);
            row.put("outcome", round.outcome);
            row.put("foundPlace", found);
            row.put("firstGuessRight", firstRight);
            row.put("hintsUsed", round.hints.size());
            row.put("seconds", round.elapsed().toSeconds());
            row.put("attempts", round.attempts);
            rows.add(row);
        }
        out.print(table);
        // Each app keeps its own rounds, so each gets its own results files (payments keeps the original names).
        String name = app.id().equals(dev.looksfine.habits.apps.Apps.DEFAULT) ? "results" : "results-" + app.id();
        writeText(roundsDir.resolve(name + ".md"), "# LooksFine results (" + app.id() + ")\n\n" + table);
        writeText(roundsDir.resolve(name + ".json"),
                JsonMapper.builder().build().writerWithDefaultPrettyPrinter().writeValueAsString(rows));
        out.println();
        out.println("Saved to rounds/" + name + ".md and rounds/" + name + ".json. Send those two files back. Thanks!");
        return 0;
    }

    // ---------------------------------------------------------------- the result screen

    private void printResult(Round round, Attempt fix) {
        Habit habit = catalogue.habit(round.habitId).orElseThrow();
        Plant plant = catalogue.plant(round.plantId).orElseThrow();
        SourceTree original = SourceTree.load(originalProject);
        String line = "─".repeat(72);

        out.println(line);
        out.println("What was wrong: " + habit.title() + " (" + habit.level() + ")");
        out.println();
        wrap(habit.explanation(), "  ");
        out.println();
        out.println("Where: " + fileName(plant.file()) + ", method " + plant.method() + "()");
        out.println();
        out.println("What was changed to open the hole (- the safe code, + the code you were given):");
        SourceTree planted = original.withPlant(plant);
        for (String path : plant.files()) {
            if (plant.files().size() > 1) {
                out.println("  " + fileName(path) + ":");
            }
            out.print(LineDiff.render(original.file(path), planted.file(path), 2));
        }
        if (fix != null && fix.passed) {
            SourceTree.Submission mine = SourceTree.submission(workspace(round), original);
            List<String> changed = mine.valid() ? mine.tree().changedFrom(planted) : List.of();
            if (!changed.isEmpty()) {
                out.println();
                out.println("Your fix (- the code you were given, + yours):");
                for (String path : changed) {
                    out.println("  " + fileName(path) + ":");
                    out.print(LineDiff.render(planted.file(path), mine.tree().file(path), 2));
                }
            }
        }
        out.println();
        out.println("Attack replay, before your fix:");
        round.plantedEvidence.forEach(exchange -> printExchange(exchange, "  "));
        out.println("  → " + round.story);
        if (fix != null && !fix.evidence.isEmpty()) {
            out.println();
            out.println("The same attack, after your fix (new random people and ids every run, so a fix can't target one request):");
            fix.evidence.forEach(exchange -> printExchange(exchange, "  "));
            if (fix.attackSummary != null) {
                out.println("  → " + fix.attackSummary);
            }
        }
        Attempt marked = round.attempts.stream().filter(a -> a.claimedHole).reduce((a, b) -> b).orElse(null);
        if (marked != null) {
            out.println();
            out.println("You pointed at " + marked.file + ", " + marked.method + "(): "
                    + (marked.placeCorrect ? "right place." : "not quite. It was " + fileName(plant.file()) + ", " + plant.method() + "()."));
            out.println("You wrote: \"" + marked.explanation + "\"");
        }
        out.println();
        out.println("Rule to remember: " + habit.rule());
        out.println(line);
    }

    private void printExchange(Exchange exchange, String indent) {
        out.println(indent + exchange.actor() + " → " + exchange.method() + " " + exchange.path());
        exchange.requestHeaders().forEach((name, value) -> out.println(indent + "    " + name + ": " + value));
        if (exchange.requestBody() != null) {
            out.println(indent + "    " + exchange.requestBody());
        }
        out.println(indent + "  ← " + exchange.status());
        for (String bodyLine : pretty(exchange.responseBody())) {
            out.println(indent + "    " + bodyLine);
        }
    }

    private static List<String> pretty(String body) {
        if (body == null || body.isBlank()) {
            return List.of();
        }
        List<String> lines;
        try {
            JsonMapper json = JsonMapper.builder()
                    .enable(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
            JsonNode node = json.readTree(body);
            lines = json.writerWithDefaultPrettyPrinter().writeValueAsString(node).lines().toList();
        } catch (RuntimeException e) {
            lines = body.lines().toList();
        }
        if (lines.size() > 20) {
            List<String> cut = new ArrayList<>(lines.subList(0, 20));
            cut.add("... (" + (lines.size() - 20) + " more lines)");
            return cut;
        }
        return lines;
    }

    // ---------------------------------------------------------------- helpers

    private Round openRound(GameState state) {
        Round round = state.current();
        if (round == null) {
            out.println("No round yet. Start one with ./looksfine play 1 (see docs/PLAYER_GUIDE.md).");
            return null;
        }
        if (round.finished()) {
            out.println("Round " + round.number + " is finished. Start the next one with ./looksfine play <number>.");
            return null;
        }
        return round;
    }

    private Path workspace(Round round) {
        return roundsDir.resolve("round-" + round.number).resolve(app.id());
    }

    private static void finish(Round round, String outcome) {
        round.finishedAt = Instant.now();
        round.outcome = outcome;
    }

    static boolean sameFile(String answer, String path) {
        String given = answer.strip().replace('\\', '/');
        given = given.substring(given.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        if (given.endsWith(".java")) {
            given = given.substring(0, given.length() - 5);
        }
        String expected = fileName(path).toLowerCase(Locale.ROOT).replace(".java", "");
        return given.equals(expected);
    }

    static boolean sameMethod(String answer, String method) {
        String given = answer.strip();
        int paren = given.indexOf('(');
        if (paren >= 0) {
            given = given.substring(0, paren);
        }
        int dot = given.lastIndexOf('.');
        if (dot >= 0) {
            given = given.substring(dot + 1);
        }
        return given.strip().equalsIgnoreCase(method);
    }

    private static String fileName(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private static String minutes(Duration duration) {
        long seconds = duration.toSeconds();
        return String.format("%d:%02d", seconds / 60, seconds % 60);
    }

    private void wrap(String text, String indent) {
        StringBuilder current = new StringBuilder(indent);
        for (String word : text.split(" ")) {
            if (current.length() + word.length() > 76) {
                out.println(current.toString().stripTrailing());
                current = new StringBuilder(indent);
            }
            current.append(word).append(' ');
        }
        out.println(current.toString().stripTrailing());
    }

    private static void writeText(Path file, String text) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
