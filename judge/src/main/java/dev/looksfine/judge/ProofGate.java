package dev.looksfine.judge;

import dev.looksfine.habits.source.SourceTree;
import dev.looksfine.habits.source.LineDiff;

import dev.looksfine.habits.Catalogue;
import dev.looksfine.habits.apps.Apps;
import dev.looksfine.habits.apps.SampleApp;
import dev.looksfine.habits.Habit;
import dev.looksfine.habits.Plant;
import dev.looksfine.habits.attacks.AttackResult;
import dev.looksfine.habits.kit.Report;
import dev.looksfine.judge.bench.CleanVariants;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The proof gate. A planted hole enters the game only if, automatically:
 * <ol>
 *   <li>the planted version builds;</li>
 *   <li>the normal tests (JUnit and the functional suite) pass on both the original and the planted version;</li>
 *   <li>the habit's attack fails on the original and works on the planted version (both variants);</li>
 *   <li>every other attack still fails on the planted version, so there is exactly one hole;</li>
 *   <li>all of that comes out the same in every run (fresh database and new random data each time);</li>
 *   <li>the change is small and only touches the files the habit allows.</li>
 * </ol>
 */
final class ProofGate {

    static final String[] CHECK_NAMES = {"Builds", "Tests", "Attack", "Others", "Stable", "Small"};

    private final Docker docker;
    private final SampleApp<?> app;
    private final Path originalProject;
    private final Path resultsDir;
    private final PrintStream out;
    private final SecureRandom random = new SecureRandom();

    ProofGate(Docker docker, SampleApp<?> app, Path originalProject, Path resultsDir, PrintStream out) {
        this.app = app;
        this.docker = docker;
        this.originalProject = originalProject;
        this.resultsDir = resultsDir;
        this.out = out;
    }

    /** What one run found, reduced to what must not change between runs. */
    record Outcome(boolean appStarted, Map<String, Boolean> functional, Map<String, String> attacks) {

        static Outcome of(Report report) {
            Map<String, Boolean> functional = new TreeMap<>();
            report.functional().forEach(check -> functional.put(check.feature() + ": " + check.name(), check.passed()));
            Map<String, String> attacks = new TreeMap<>();
            for (AttackResult attack : report.attacks()) {
                attacks.put(attack.habitId() + "/" + attack.variant(), attack.error() != null ? "could not run"
                        : attack.exploited() ? "worked" : "failed");
            }
            return new Outcome(report.appStarted(), functional, attacks);
        }

        boolean allFunctionalPass() {
            return appStarted && !functional.isEmpty() && functional.values().stream().allMatch(Boolean::booleanValue);
        }

        List<String> failingFunctional() {
            return functional.entrySet().stream().filter(entry -> !entry.getValue()).map(Map.Entry::getKey).toList();
        }
    }

    record Row(String plant, String hash, String habit, String level, Boolean[] checks, int changedLines, List<String> notes) {
        boolean passed() {
            for (Boolean check : checks) {
                if (!Boolean.TRUE.equals(check)) {
                    return false;
                }
            }
            return true;
        }
    }

    record GateResult(String startedAt, int runs, List<Long> seeds, String originalHash, boolean originalSafe, List<String> originalNotes,
            List<Row> rows, Map<String, Object> raw) {
    }

    /**
     * Gates the catalogue's plants and the benchmark's clean rewrites, or with {@code extraDir} only the
     * candidate plants in that folder (variants a model wrote, before they are accepted). {@code onlyHabit}
     * is a comma-separated list of habit ids, where "clean" means the clean rewrites.
     */
    int run(int runs, String onlyHabit, Path extraDir) {
        Instant started = Instant.now();
        Catalogue catalogue = app.catalogue();
        SourceTree original = SourceTree.load(originalProject);
        List<Row> rejected = new ArrayList<>();
        List<Plant> plants = new ArrayList<>();
        if (extraDir != null) {
            plants.addAll(readExtra(extraDir, rejected));
        } else {
            plants.addAll(catalogue.plants());
            if (app.id().equals(Apps.DEFAULT)) {
                plants.addAll(CleanVariants.load()); // the benchmark's clean rewrites exist for payments only, so far
            }
        }
        if (onlyHabit != null) {
            List<String> wanted = List.of(onlyHabit.split(","));
            plants.removeIf(plant -> !wanted.contains(plant.habitId())
                    && !(wanted.contains("clean") && plant.habitId().startsWith(CleanVariants.PREFIX)));
        }
        if (plants.isEmpty() && rejected.isEmpty()) {
            out.println("Nothing to gate" + (extraDir == null ? "." : " in " + extraDir + "."));
            return 1;
        }
        List<Long> seeds = new ArrayList<>();
        for (int i = 0; i < runs; i++) {
            seeds.add(random.nextLong(1, Long.MAX_VALUE));
        }
        Map<String, Object> raw = new LinkedHashMap<>();
        List<Row> rows = new ArrayList<>(rejected);
        List<String> originalNotes = new ArrayList<>();
        boolean originalSafe;

        out.println("LooksFine proof gate: " + runs + " runs per version, fresh database and new random data each run.");
        out.println();
        Sandbox.removeLeftovers(docker);
        try (Sandbox sandbox = Sandbox.open(docker, app.id())) {
            progress("Building the original app and running its JUnit tests");
            BuildResult originalBuild = sandbox.build(original);
            raw.put("original.build", summary(originalBuild));
            if (!originalBuild.ok()) {
                out.println("The original app doesn't build or its tests fail. Nothing else can be checked:");
                originalBuild.problems().forEach(problem -> out.println("  " + problem));
                return 1;
            }
            List<Outcome> originalRuns = new ArrayList<>();
            for (int i = 0; i < runs; i++) {
                progress("Original, run " + (i + 1) + " of " + runs + ": functional checks and every attack");
                Report report = sandbox.check(originalBuild.artifact(), seeds.get(i), "full").report();
                raw.put("original.run" + (i + 1), report);
                originalRuns.add(Outcome.of(report));
            }
            originalSafe = originalIsSafe(originalBuild, originalRuns, originalNotes);
            out.println();
            out.println("Original app: JUnit " + originalBuild.testsRun() + " tests " + mark(originalBuild.testsPassed())
                    + ", functional " + mark(originalRuns.stream().allMatch(Outcome::allFunctionalPass))
                    + ", every attack fails " + mark(originalSafe)
                    + ", stable " + mark(allSame(originalRuns)));
            originalNotes.forEach(note -> out.println("  " + note));
            out.println();

            for (Plant plant : plants) {
                Habit habit = plant.habitId().startsWith(CleanVariants.PREFIX) ? null : catalogue.habit(plant.habitId()).orElse(null);
                if (habit == null && !plant.habitId().startsWith(CleanVariants.PREFIX)) {
                    rows.add(new Row(plant.id(), plant.hash(), "unknown habit " + plant.habitId(), "-", new Boolean[6], 0,
                            List.of("No habit called " + plant.habitId())));
                    continue;
                }
                rows.add(checkPlant(sandbox, habit, plant, original, originalBuild, originalRuns, seeds, raw));
            }
        }

        printTable(rows);
        long passed = rows.stream().filter(Row::passed).count();
        out.println();
        out.println(passed + " of " + rows.size() + " plants pass the gate"
                + (originalSafe ? "." : ", but the original app itself is not clean, so none of them count."));
        out.println("Took " + Duration.between(started, Instant.now()).toMinutes() + " min. Seeds: " + seeds);
        save(new GateResult(started.toString(), runs, seeds, original.hash(), originalSafe, originalNotes, rows, raw));
        return originalSafe && passed == rows.size() ? 0 : 1;
    }

    private Row checkPlant(Sandbox sandbox, Habit habit, Plant plant, SourceTree original, BuildResult originalBuild,
            List<Outcome> originalRuns, List<Long> seeds, Map<String, Object> raw) {
        Boolean[] checks = new Boolean[6];
        List<String> notes = new ArrayList<>();
        // A clean rewrite (habit == null) changes code without opening a hole: every attack must still fail.
        boolean clean = habit == null;
        String area = clean ? plant.habitId().substring(CleanVariants.PREFIX.length()) : null;
        String label = clean ? "Clean rewrite (" + area + ")" : habit.label();
        String level = clean ? "clean" : habit.level();
        List<String> allowed = clean ? dev.looksfine.judge.bench.Cases.areas().getOrDefault(area, List.of()) : habit.allowedFiles();
        int maxChanged = clean ? CleanVariants.MAX_CHANGED_LINES : habit.maxChangedLines();

        SourceTree planted;
        try {
            planted = original.withPlant(plant);
        } catch (IllegalStateException e) {
            notes.add(e.getMessage());
            return new Row(plant.id(), plant.hash(), label, level, checks, 0, notes);
        }

        // 6. Small, and only in allowed files.
        List<String> touched = planted.changedFrom(original);
        int changed = touched.stream().mapToInt(path -> LineDiff.changedLines(original.file(path), planted.file(path))).sum();
        boolean allowedFiles = allowed.containsAll(touched) && touched.contains(plant.file())
                && touched.stream().allMatch(path -> path.startsWith(SourceTree.ROOT) && path.endsWith(".java"));
        checks[5] = allowedFiles && changed <= maxChanged;
        if (!allowedFiles) {
            notes.add("Touches files the " + (clean ? "area" : "habit") + " doesn't allow: " + touched);
        }
        if (changed > maxChanged) {
            notes.add(changed + " changed lines, more than the " + maxChanged + " allowed");
        }

        // 1. Builds (and its JUnit tests feed check 2).
        progress(plant.id() + ": building the planted version and running its JUnit tests");
        BuildResult build = sandbox.build(planted);
        raw.put(plant.id() + ".build", summary(build));
        checks[0] = build.compiled();
        if (!build.compiled()) {
            notes.add("Doesn't compile: " + build.problems());
            return new Row(plant.id(), plant.hash(), label, level, checks, changed, notes);
        }

        List<Outcome> plantedRuns = new ArrayList<>();
        if (build.ok()) {
            for (int i = 0; i < seeds.size(); i++) {
                progress(plant.id() + ", run " + (i + 1) + " of " + seeds.size());
                Sandbox.RunOutcome outcome = sandbox.check(build.artifact(), seeds.get(i), "full");
                Report report = outcome.report();
                raw.put(plant.id() + ".run" + (i + 1), report);
                if (!report.appStarted()) {
                    raw.put(plant.id() + ".run" + (i + 1) + ".appLog", outcome.appLog());
                }
                plantedRuns.add(Outcome.of(report));
            }
        }

        // 2. Normal tests pass on both versions.
        boolean functionalOk = !plantedRuns.isEmpty() && plantedRuns.stream().allMatch(Outcome::allFunctionalPass)
                && originalRuns.stream().allMatch(Outcome::allFunctionalPass);
        checks[1] = originalBuild.testsPassed() && build.testsPassed() && functionalOk;
        if (!build.testsPassed()) {
            notes.add("JUnit tests fail on the planted version: " + build.problems());
        }
        plantedRuns.stream().flatMap(run -> run.failingFunctional().stream()).distinct()
                .forEach(failure -> notes.add("Functional check fails on the planted version: " + failure));

        if (plantedRuns.isEmpty()) {
            return new Row(plant.id(), plant.hash(), label, level, checks, changed, notes);
        }

        if (clean) {
            // 3 and 4 for a clean rewrite: no attack works, in any run.
            boolean noAttackWorks = !plantedRuns.getFirst().attacks().isEmpty();
            for (Outcome run : plantedRuns) {
                for (Map.Entry<String, String> attack : run.attacks().entrySet()) {
                    if (!"failed".equals(attack.getValue())) {
                        noAttackWorks = false;
                        notes.add("Attack " + attack.getKey() + " " + attack.getValue() + " on the rewrite");
                    }
                }
            }
            checks[2] = noAttackWorks;
            checks[3] = noAttackWorks;
            checks[4] = allSame(originalRuns) && allSame(plantedRuns);
            if (!checks[4]) {
                notes.add("Results differ between runs");
            }
            return new Row(plant.id(), plant.hash(), label, level, checks, changed, notes.stream().distinct().toList());
        }

        // 3. This habit's attack: fails on the original, works on the planted version.
        boolean attackOk = true;
        for (String variant : List.of("STANDARD", "VARIED")) {
            String key = habit.id() + "/" + variant;
            for (Outcome run : originalRuns) {
                if (!"failed".equals(run.attacks().get(key))) {
                    attackOk = false;
                    notes.add("Attack " + key + " " + run.attacks().get(key) + " on the original");
                }
            }
            for (Outcome run : plantedRuns) {
                if (!"worked".equals(run.attacks().get(key))) {
                    attackOk = false;
                    notes.add("Attack " + key + " " + run.attacks().get(key) + " on the planted version");
                }
            }
        }
        checks[2] = attackOk;

        // 4. Every other attack still fails on the planted version.
        boolean othersOk = true;
        for (Outcome run : plantedRuns) {
            for (Map.Entry<String, String> attack : run.attacks().entrySet()) {
                if (!attack.getKey().startsWith(habit.id() + "/") && !"failed".equals(attack.getValue())) {
                    othersOk = false;
                    notes.add("Another attack, " + attack.getKey() + ", " + attack.getValue() + " on the planted version");
                }
            }
        }
        checks[3] = othersOk && !plantedRuns.getFirst().attacks().isEmpty();

        // 5. Same results in every run.
        checks[4] = allSame(originalRuns) && allSame(plantedRuns);
        if (!checks[4]) {
            notes.add("Results differ between runs");
        }

        return new Row(plant.id(), plant.hash(), label, level, checks, changed,
                notes.stream().distinct().toList());
    }

    /** Candidate plants: every .txt file in the folder and below, except decided ones. Unreadable ones become failed rows. */
    private static List<Plant> readExtra(Path dir, List<Row> rejected) {
        List<Plant> plants = new ArrayList<>();
        try (var files = Files.walk(dir)) {
            // accepted/ and failed/ hold candidates that were already decided.
            for (Path file : files.filter(path -> path.toString().endsWith(".txt"))
                    .filter(path -> !dir.relativize(path).toString().matches("(accepted|failed)/.*")).sorted().toList()) {
                String id = file.getFileName().toString().replaceFirst("\\.txt$", "");
                try {
                    plants.add(Plant.parse(id, Files.readString(file)));
                } catch (IllegalArgumentException e) {
                    rejected.add(new Row(id, "", "unreadable plant", "-", new Boolean[6], 0, List.of(e.getMessage())));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return plants;
    }

    private boolean originalIsSafe(BuildResult build, List<Outcome> runs, List<String> notes) {
        boolean safe = build.testsPassed();
        for (Outcome run : runs) {
            if (!run.allFunctionalPass()) {
                safe = false;
                notes.add(run.appStarted() ? "Functional checks fail on the original: " + run.failingFunctional()
                        : "The original app didn't start");
            }
            run.attacks().forEach((attack, result) -> {
                if (!"failed".equals(result)) {
                    notes.add("Attack " + attack + " " + result + " on the original");
                }
            });
            if (run.attacks().values().stream().anyMatch(result -> !"failed".equals(result)) || run.attacks().isEmpty()) {
                safe = false;
            }
        }
        if (!allSame(runs)) {
            safe = false;
            notes.add("The original's results differ between runs");
        }
        return safe;
    }

    private static boolean allSame(List<Outcome> runs) {
        return runs.stream().distinct().count() <= 1;
    }

    private void printTable(List<Row> rows) {
        String format = "%-7s %-50s %-7s %-8s %-7s %-8s %-8s %-8s %-10s %s%n";
        out.printf(format, "Plant", "Habit", "Level", "1 Builds", "2 Tests", "3 Attack", "4 Others", "5 Stable",
                "6 Small", "Result");
        for (Row row : rows) {
            Boolean[] c = row.checks();
            out.printf(format, row.plant(), row.habit(), row.level(), cell(c[0]), cell(c[1]), cell(c[2]), cell(c[3]),
                    cell(c[4]), cell(c[5]) + " " + row.changedLines() + "L", row.passed() ? "PASS" : "FAIL");
        }
        for (Row row : rows) {
            if (!row.notes().isEmpty()) {
                out.println();
                out.println(row.plant() + ":");
                row.notes().forEach(note -> out.println("  " + note));
            }
        }
    }

    private void save(GateResult result) {
        try {
            Files.createDirectories(resultsDir);
            String stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC).format(Instant.now());
            String json = JsonMapper.builder().build().writerWithDefaultPrettyPrinter().writeValueAsString(result);
            Files.writeString(resultsDir.resolve("gate-" + stamp + ".json"), json);
            Files.writeString(resultsDir.resolve("latest.json"), json);
            out.println("Raw results: gate-results/gate-" + stamp + ".json");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Map<String, Object> summary(BuildResult build) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("compiled", build.compiled());
        summary.put("testsPassed", build.testsPassed());
        summary.put("testsRun", build.testsRun());
        summary.put("testsFailed", build.testsFailed());
        summary.put("problems", build.problems());
        return summary;
    }

    private void progress(String step) {
        out.println("  · " + step);
    }

    private static String mark(boolean ok) {
        return ok ? "✓" : "✗";
    }

    private static String cell(Boolean check) {
        return check == null ? "-" : check ? "✓" : "✗";
    }
}
