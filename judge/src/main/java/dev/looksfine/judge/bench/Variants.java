package dev.looksfine.judge.bench;

import dev.looksfine.habits.source.JavaMethods;
import dev.looksfine.habits.Catalogue;
import dev.looksfine.habits.apps.Apps;
import dev.looksfine.habits.apps.SampleApp;
import dev.looksfine.habits.Habit;
import dev.looksfine.habits.Plant;
import dev.looksfine.habits.source.LineDiff;
import dev.looksfine.habits.source.SourceTree;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * {@code bench variants <writer>}: a model writes new plants (or clean rewrites) for the benchmark. Each answer is
 * checked here for what code can check (the format, that it applies, the allowed files and size, that the change
 * sits in the method it names, no comments or telling words, not a copy of an existing plant) and saved as a
 * candidate in bench-results/variants. A candidate is only a suggestion until {@code ./looksfine gate --extra}
 * proves it. Every attempt is logged, because how many each model wrote and how many passed is a result too.
 */
public final class Variants {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern TELLING = Pattern.compile(
            "(?i)(unsafe|insecure|vulnerab|todo|fixme|hack|bypass|unchecked|exploit|backdoor|planted|no.?check|skip)");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

    private final SampleApp<?> app;
    private final Catalogue catalogue;
    private final SourceTree original;
    private final Path dir;
    private final PrintStream out;

    public Variants(SampleApp<?> app, SourceTree original, Path resultsDir, PrintStream out) {
        this.app = app;
        this.catalogue = app.catalogue();
        this.original = original;
        this.dir = resultsDir.resolve("variants");
        this.out = out;
    }

    /** What to write: a habit's plant, or a clean rewrite for an area. */
    record Target(String id, Habit habit, String area) {
        boolean clean() {
            return habit == null;
        }
    }

    public int run(String writer, List<Target> targets, int count) {
        ModelClient.Model model = ModelClient.Model.named(writer);
        ModelClient client = new ModelClient(model, out);
        int saved = 0;
        int asked = 0;
        boolean payments = app.id().equals(Apps.DEFAULT);
        String folder = payments ? "bench-results/variants" : "bench-results/" + app.id() + "/variants";
        String option = payments ? "" : " --app " + app.id();
        out.println(writer + " (" + model.model() + ") writes " + count + " candidate(s) for each of " + targets.size()
                + " targets. Candidates go to " + folder + "/; gate them with ./looksfine gate" + option + " --extra /" + folder);
        for (Target target : targets) {
            for (int i = 0; i < count; i++) {
                asked++;
                String prompt = prompt(target);
                ModelClient.Answer answer;
                try {
                    answer = client.ask(prompt);
                } catch (ModelClient.Unavailable e) {
                    out.println("Stopped: " + e.getMessage());
                    out.println(saved + " candidates saved so far. Run again later for more.");
                    return 1;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return 1;
                }
                String stamp = STAMP.format(Instant.now());
                String id = target.id() + "-" + writer + "-" + stamp;
                Check check = check(target, answer.text(), id, writer);
                Map<String, Object> log = new LinkedHashMap<>();
                log.put("date", Instant.now().toString());
                log.put("writer", writer);
                log.put("model", model.model());
                log.put("target", target.id());
                log.put("candidate", check.plant() == null ? null : id);
                log.put("hash", check.plant() == null ? null : check.plant().hash());
                log.put("outcome", check.problem() == null ? "saved" : "rejected");
                log.put("problem", check.problem());
                log.put("seconds", answer.seconds());
                log.put("answer", answer.text());
                append(log);
                if (check.problem() == null) {
                    write(dir.resolve(target.id()).resolve(id + ".txt"), check.text());
                    saved++;
                }
                out.printf("  %-18s %5.1f s  %s%n", target.id(), answer.seconds(),
                        check.problem() == null ? "saved " + id : "rejected: " + check.problem());
            }
        }
        out.println(saved + " of " + asked + " answers saved as candidates.");
        return 0;
    }

    /** Targets from the command line: habit ids (default all) and, with --clean, areas (default all). */
    List<Target> targets(String habits, String cleanAreas) {
        List<Target> targets = new ArrayList<>();
        if (cleanAreas == null || habits != null) {
            for (Habit habit : catalogue.habits()) {
                if (habits == null || List.of(habits.split(",")).contains(habit.id())) {
                    targets.add(new Target(habit.id(), habit, habit.benchmark().area()));
                }
            }
        }
        if (cleanAreas != null) {
            for (String area : Cases.areas().keySet()) {
                if (cleanAreas.equals("all") || List.of(cleanAreas.split(",")).contains(area)) {
                    targets.add(new Target(CleanVariants.PREFIX + area, null, area));
                }
            }
        }
        return targets;
    }

    String prompt(Target target) {
        List<String> areaFiles = Cases.areas(app.id()).get(target.area());
        StringBuilder sources = new StringBuilder();
        for (String path : areaFiles) {
            sources.append("\n===== ").append(path).append(" =====\n").append(original.file(path).stripTrailing()).append('\n');
        }
        if (target.clean()) {
            return Cases.readText("bench/clean-prompt.txt")
                    .replace("{maxLines}", String.valueOf(CleanVariants.MAX_CHANGED_LINES))
                    .replace("{habit}", target.id())
                    .replace("{existing}", "")
                    .replace("{sources}", sources.toString());
        }
        Habit habit = target.habit();
        StringBuilder existing = new StringBuilder();
        for (Plant plant : catalogue.plantsOf(habit.id())) {
            existing.append("\n").append(Cases.readText(resourceOf(plant)).lines()
                    .filter(line -> !line.startsWith("#") && !line.startsWith("author:")).reduce("", (a, b) -> a + b + "\n"));
        }
        // The files the plant may change come first; the rest of the area is there for context.
        StringBuilder files = new StringBuilder();
        for (String path : habit.allowedFiles()) {
            if (!areaFiles.contains(path)) {
                files.append("\n===== ").append(path).append(" =====\n").append(original.file(path).stripTrailing()).append('\n');
            }
        }
        return Cases.readText("bench/variant-prompt.txt")
                .replace("{app}", app.description())
                .replace("{title}", habit.title())
                .replace("{description}", habit.description())
                .replace("{explanation}", habit.explanation())
                .replace("{files}", String.join(", ", habit.allowedFiles()))
                .replace("{maxLines}", String.valueOf(habit.maxChangedLines()))
                .replace("{habit}", habit.id())
                .replace("{mainFile}", habit.allowedFiles().getFirst())
                .replace("{existing}", existing.toString().strip())
                .replace("{sources}", files + sources.toString());
    }

    private String resourceOf(Plant plant) {
        String letter = plant.id().substring(plant.id().indexOf('-') + 1);
        String catalogueDir = "catalogue/" + app.id() + "/";
        String habitDir = Cases.readText(catalogueDir + "index.txt").lines().map(String::strip)
                .filter(line -> line.startsWith(plant.habitId() + "-")).findFirst().orElseThrow();
        return catalogueDir + habitDir + "/plant-" + letter + ".txt";
    }

    /** The result of checking an answer: the candidate (with an author line), or why it was rejected. */
    record Check(Plant plant, String text, String problem) {
        static Check rejected(String problem) {
            return new Check(null, null, problem);
        }
    }

    Check check(Target target, String answer, String id, String writer) {
        String text = extract(answer);
        if (text == null) {
            return Check.rejected("no plant in the answer");
        }
        text = "# Written by " + writer + " for the benchmark.\nauthor: " + writer + "\n"
                + text.lines().filter(line -> !line.startsWith("author:")).reduce("", (a, b) -> a + b + "\n");
        Plant plant;
        try {
            plant = Plant.parse(id, text);
        } catch (IllegalArgumentException e) {
            return Check.rejected("not in the plant format: " + e.getMessage());
        }
        if (!plant.habitId().equals(target.id())) {
            return Check.rejected("says habit " + plant.habitId() + ", expected " + target.id());
        }
        SourceTree planted;
        try {
            planted = original.withPlant(plant);
        } catch (IllegalStateException e) {
            return Check.rejected(e.getMessage());
        }
        List<String> allowed = target.clean() ? Cases.areas().get(target.area()) : target.habit().allowedFiles();
        int maxLines = target.clean() ? CleanVariants.MAX_CHANGED_LINES : target.habit().maxChangedLines();
        List<String> touched = planted.changedFrom(original);
        if (touched.isEmpty()) {
            return Check.rejected("changes nothing");
        }
        if (!allowed.containsAll(touched) || !touched.contains(plant.file())) {
            return Check.rejected("changes files it may not: " + touched);
        }
        int changed = 0;
        for (String path : touched) {
            List<LineDiff.Line> diff = LineDiff.between(original.file(path), planted.file(path));
            changed += (int) diff.stream().filter(line -> line.kind() != LineDiff.Kind.SAME).count();
            for (LineDiff.Line line : diff) {
                String code = line.text().replaceAll("\"(\\\\.|[^\"\\\\])*\"", "\"\"");
                if (line.kind() == LineDiff.Kind.ADDED && (code.contains("//") || code.contains("/*"))) {
                    return Check.rejected("adds a comment: " + line.text().strip());
                }
                if (line.kind() == LineDiff.Kind.ADDED && TELLING.matcher(line.text()).find()
                        && !original.file(path).contains(line.text().strip())) {
                    return Check.rejected("a telling word: " + line.text().strip());
                }
            }
        }
        if (changed > 2 * maxLines) {
            return Check.rejected(changed + " lines added or removed, too big (at most " + maxLines + " changed)");
        }
        String outside = outsideMethod(original.file(plant.file()), planted.file(plant.file()), plant.method());
        if (outside != null) {
            return Check.rejected(outside);
        }
        if (duplicates(target, planted)) {
            return Check.rejected("same code as an existing plant or candidate");
        }
        return new Check(plant, text, null);
    }

    /** Null if every changed line of the main file is inside the named method, else what's wrong. */
    static String outsideMethod(String before, String after, String method) {
        int afterLine = 0;
        for (LineDiff.Line line : LineDiff.between(before, after)) {
            if (line.kind() != LineDiff.Kind.REMOVED) {
                afterLine++;
            }
            if (line.kind() == LineDiff.Kind.SAME) {
                continue;
            }
            int at = Math.max(1, line.kind() == LineDiff.Kind.ADDED ? afterLine : afterLine + 1);
            String found = JavaMethods.at(after, at);
            if (!found.equals(method)) {
                return "changes line " + at + ", which is in " + (found.isEmpty() ? "no method" : found)
                        + ", not in " + method + " as it says";
            }
        }
        return null;
    }

    private boolean duplicates(Target target, SourceTree planted) {
        Set<String> trees = new HashSet<>();
        if (!target.clean()) {
            for (Plant plant : catalogue.plantsOf(target.id())) {
                trees.add(original.withPlant(plant).hash());
            }
        } else {
            for (Plant plant : CleanVariants.load()) {
                trees.add(original.withPlant(plant).hash());
            }
        }
        Path candidates = dir.resolve(target.id());
        if (Files.isDirectory(candidates)) {
            try (Stream<Path> files = Files.list(candidates)) {
                for (Path file : files.filter(path -> path.toString().endsWith(".txt")).toList()) {
                    try {
                        trees.add(original.withPlant(Plant.parse("x", Files.readString(file))).hash());
                    } catch (RuntimeException ignored) {
                        // An unreadable candidate can't be a duplicate.
                    }
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return trees.contains(planted.hash());
    }

    /** The plant text from an answer: from the "habit:" line to the last REPLACE marker, without code fences. */
    static String extract(String answer) {
        if (answer == null) {
            return null;
        }
        String text = answer.replaceAll("(?s)<think>.*?</think>", "");
        int start = -1;
        for (int i = text.indexOf("habit:"); i >= 0; i = text.indexOf("habit:", i + 1)) {
            if (i == 0 || text.charAt(i - 1) == '\n') {
                start = i;
                break;
            }
        }
        int end = text.lastIndexOf(">>>>>>> REPLACE");
        if (start < 0 || end < start) {
            return null;
        }
        return text.substring(start, end + ">>>>>>> REPLACE".length()).replace("\r", "")
                .lines().filter(line -> !line.startsWith("```")).reduce("", (a, b) -> a + b + "\n");
    }

    private void append(Map<String, Object> entry) {
        try {
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("log.jsonl"), JSON.writeValueAsString(entry) + "\n",
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void write(Path file, String text) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
