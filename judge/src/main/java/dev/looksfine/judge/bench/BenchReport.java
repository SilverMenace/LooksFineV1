package dev.looksfine.judge.bench;

import dev.looksfine.habits.Plant;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * Builds the results from the saved raw answers only (nothing is asked again): bench-results/report.md for
 * people, results.json for charts, and hand-check.md, a fixed sample of graded answers to check by hand.
 * Only the test set counts; tuning cases are left out.
 */
public final class BenchReport {

    private static final int BOOTSTRAP = 4000;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final RawStore store;
    private final Path resultsDir;
    private final PrintStream out;

    public BenchReport(RawStore store, Path resultsDir, PrintStream out) {
        this.store = store;
        this.resultsDir = resultsDir;
        this.out = out;
    }

    /** One reviewer's graded runs on one case. */
    record Graded(Cases.Case benchCase, List<Grader.Outcome> runs, List<List<Finding>> findings) {

        /** Share of this case's runs that came out right: caught (planted) or quiet (clean). */
        double score() {
            List<Grader.Outcome> counted = benchCase.clean()
                    ? runs.stream().filter(outcome -> outcome != Grader.Outcome.INVALID).toList() : runs;
            if (counted.isEmpty()) {
                return Double.NaN;
            }
            Grader.Outcome good = benchCase.clean() ? Grader.Outcome.QUIET : Grader.Outcome.CAUGHT;
            return counted.stream().filter(outcome -> outcome == good).count() / (double) counted.size();
        }

        /** On a planted case, the share of runs that found the right method, whatever type they called it. */
        double placeScore() {
            if (benchCase.clean() || runs.isEmpty()) {
                return Double.NaN;
            }
            return runs.stream().filter(o -> o == Grader.Outcome.CAUGHT || o == Grader.Outcome.PLACE_ONLY).count()
                    / (double) runs.size();
        }
    }

    /** A rate with its 95% range, over cases. */
    record Rate(double value, double low, double high, int cases) {
        String text() {
            return cases == 0 ? "-" : String.format("%.0f%% (%.0f-%.0f%%)", 100 * value, 100 * low, 100 * high);
        }
    }

    public int write(List<Cases.Case> allCases, ReviewPrompt prompt, String split) {
        List<Cases.Case> cases = allCases.stream().filter(c -> c.gated() && c.split().equals(split)).toList();
        String suffix = split.equals("test") ? "" : "-" + split;
        Map<String, List<Graded>> byReviewer = new LinkedHashMap<>();
        Map<String, String> kinds = new LinkedHashMap<>();
        for (String reviewer : store.reviewers(prompt.hash())) {
            byReviewer.put(reviewer, grade(cases, prompt.hash(), reviewer, false));
            kinds.put(reviewer, kind(prompt.hash(), reviewer, cases));
        }
        for (String scanner : store.reviewers(Scanners.STORE)) {
            byReviewer.put(scanner, grade(cases, Scanners.STORE, scanner, true));
            kinds.put(scanner, "scanner");
        }
        byReviewer.values().removeIf(List::isEmpty);
        if (byReviewer.isEmpty()) {
            out.println("No saved answers for prompt " + prompt.hash() + " on the " + split + " set yet. Run ./looksfine bench run <reviewer>.");
            return 1;
        }

        long planted = cases.stream().filter(c -> !c.clean()).count();
        long clean = cases.size() - planted;
        StringBuilder md = new StringBuilder();
        md.append("# LooksFine benchmark results\n\n");
        md.append("Which lazy security habits do AI reviewers and scanners miss in Spring Boot code that passes all its tests?\n\n");
        if (!split.equals("test")) {
            md.append("**This is the " + split + " set, used to adjust the prompt. These are not results.**\n\n");
        }
        md.append(String.format("Generated %s from the saved raw answers. " + split + " set: %d planted holes and %d clean cases, all"
                + " passed the proof gate. Prompt %s. Ranges are 95%% bootstrap intervals over cases.%n%n",
                LocalDate.now(), planted, clean, prompt.hash()));

        md.append("## Summary\n\n");
        md.append("| Reviewer | Kind | Holes caught | Right place, any type\\* | Right place, wrong type | False alarms on clean code | Invalid answers | Runs saved |\n");
        md.append("|---|---|---|---|---|---|---|---|\n");
        Map<String, Object> json = new LinkedHashMap<>();
        for (Map.Entry<String, List<Graded>> entry : byReviewer.entrySet()) {
            List<Graded> graded = entry.getValue();
            List<Graded> plantedCases = graded.stream().filter(g -> !g.benchCase().clean()).toList();
            Rate caught = rate(plantedCases, false);
            Rate anyType = placeRate(plantedCases);
            Rate falseAlarms = rate(graded.stream().filter(g -> g.benchCase().clean()).toList(), true);
            long placeOnly = count(graded, Grader.Outcome.PLACE_ONLY);
            long invalid = count(graded, Grader.Outcome.INVALID);
            long runs = graded.stream().mapToLong(g -> g.runs().size()).sum();
            md.append(String.format("| %s | %s | %s | %s | %d runs | %s | %d | %d |%n", entry.getKey(), kinds.get(entry.getKey()),
                    caught.text(), anyType.text(), placeOnly, falseAlarms.text(), invalid, runs));
            json.put(entry.getKey(), Map.of("kind", kinds.get(entry.getKey()), "caught", caught,
                    "rightPlaceAnyType", anyType, "falseAlarms", falseAlarms,
                    "placeOnlyRuns", placeOnly, "invalidRuns", invalid, "runs", runs, "perHabit", perHabit(graded),
                    "caughtByAuthor", byAuthor(entry.getKey(), graded)));
        }
        md.append("\n\\* Added after the test runs had started, once a hand check (kept in the private repository) found that many")
                .append(" \"right place, wrong type\" answers described the hole correctly under another type's name. The")
                .append(" frozen grading is \"Holes caught\"; this column is the looser view, not a replacement.\n");

        md.append("\n## Holes caught, per habit\n\nRuns that caught the hole, out of runs saved, over all of the habit's cases.\n\n");
        List<String> reviewers = List.copyOf(byReviewer.keySet());
        md.append("| Habit | Cases |");
        reviewers.forEach(reviewer -> md.append(' ').append(reviewer).append(" |"));
        md.append("\n|---|---|").append("---|".repeat(reviewers.size())).append('\n');
        Map<String, String> habitLabels = new TreeMap<>();
        cases.stream().filter(c -> !c.clean()).forEach(c -> habitLabels.put(c.habit().id(), c.habit().label()));
        for (Map.Entry<String, String> habit : habitLabels.entrySet()) {
            long habitCases = cases.stream().filter(c -> !c.clean() && c.habit().id().equals(habit.getKey())).count();
            md.append("| ").append(habit.getValue()).append(" | ").append(habitCases).append(" |");
            for (String reviewer : reviewers) {
                int[] counts = perHabit(byReviewer.get(reviewer)).getOrDefault(habit.getKey(), new int[2]);
                md.append(' ').append(counts[1] == 0 ? "-" : counts[0] + "/" + counts[1]).append(" |");
            }
            md.append('\n');
        }

        md.append("\n## Who wrote the case\n\nA model may recognise a variant it wrote, so those results are shown apart (\"own\"). ")
                .append("A case written by one Claude model counts as another model's for the other Claude reviewers, ")
                .append("though they come from the same family.\n\n");
        boolean anyHand = cases.stream().anyMatch(c -> !c.clean() && Plant.HAND.equals(c.author()));
        md.append(anyHand ? "| Reviewer | Hand-written | Written by another model | Written by itself |\n|---|---|---|---|\n"
                : "| Reviewer | Written by another model | Written by itself |\n|---|---|---|\n");
        for (Map.Entry<String, List<Graded>> entry : byReviewer.entrySet()) {
            Map<String, Rate> byAuthor = byAuthor(entry.getKey(), entry.getValue());
            md.append("| ").append(entry.getKey()).append(" |");
            if (anyHand) {
                md.append(' ').append(byAuthor.get("hand").text()).append(" |");
            }
            md.append(' ').append(byAuthor.get("other").text()).append(" | ").append(byAuthor.get("own").text()).append(" |\n");
        }

        md.append("\n## False alarms on clean code\n\nEvery finding on a clean case, to check by hand: some may be real problems in the sample app.\n\n");
        for (Map.Entry<String, List<Graded>> entry : byReviewer.entrySet()) {
            for (Graded g : entry.getValue()) {
                if (!g.benchCase().clean()) {
                    continue;
                }
                for (int run = 0; run < g.findings().size(); run++) {
                    for (Finding finding : g.findings().get(run)) {
                        md.append(String.format("- %s, %s, run %d: %s %s: %s%n", entry.getKey(), g.benchCase().id(), run + 1,
                                finding.type(), place(finding), oneLine(finding.why())));
                    }
                }
            }
        }

        md.append("\n## How this was measured\n\n");
        md.append("- Every reviewer sees the same files (the case's area) and the same prompt, which asks for a review and never says a problem exists.\n");
        md.append("- A catch needs a finding in the right method with an accepted type of problem, checked by code (habit.json, `benchmark`). The right place with a different type is shown separately and counts as a miss.\n");
        md.append("- AI reviewers run 3 times per case; a case's score is the share of its runs that caught the hole. Scanners run once.\n");
        md.append("- An answer that isn't valid JSON counts as a miss on a planted case and is left out on a clean case.\n");
        if (kinds.containsValue("AI via Claude Code")) {
            md.append("- \"AI via Claude Code\" reviewers answered the same prompt text (`bench prompts`) through `claude -p` with no")
                    .append(" tools, no MCP servers and the system prompt \"You are a helpful assistant.\", from an empty folder.")
                    .append(" Not the same setup as the API reviewers (settings like temperature can't be set), so compare them with care.")
                    .append(" Claude Opus 5.5 wrote many of the plants, so Claude models may share its blind spots.\n");
        }
        md.append("- Raw answers, with model name, date and settings: `bench-results/raw/`. A sample to check by hand: `bench-results/hand-check.md`.\n");

        try {
            Files.createDirectories(resultsDir);
            Files.writeString(resultsDir.resolve("report" + suffix + ".md"), md.toString());
            Files.writeString(resultsDir.resolve("results" + suffix + ".json"), JSON.writerWithDefaultPrettyPrinter().writeValueAsString(
                    Map.of("prompt", prompt.hash(), "plantedCases", planted, "cleanCases", clean, "reviewers", json)));
            Files.writeString(resultsDir.resolve("hand-check" + suffix + ".md"), handCheck(byReviewer));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String summary = md.substring(md.indexOf("## Summary"), md.indexOf("\n## Holes caught"));
        out.println(summary.strip());
        out.println();
        out.println("Full report: bench-results/report" + suffix + ".md (also results" + suffix + ".json and hand-check" + suffix + ".md)");
        return 0;
    }

    private List<Graded> grade(List<Cases.Case> cases, String storeKey, String reviewer, boolean scanner) {
        List<Graded> graded = new ArrayList<>();
        for (Cases.Case c : cases) {
            List<Grader.Outcome> outcomes = new ArrayList<>();
            List<List<Finding>> findings = new ArrayList<>();
            for (int run = 1; ; run++) {
                var record = store.read(storeKey, reviewer, c.id(), run);
                if (record.isEmpty()) {
                    break;
                }
                Finding.Parsed parsed = scanner ? new Finding.Parsed(Scanners.findings(record.get(), c), null)
                        : Finding.parse(record.get().path("answer").asString(""));
                outcomes.add(Grader.grade(c, parsed));
                findings.add(parsed.valid() ? parsed.findings() : List.of());
            }
            if (!outcomes.isEmpty()) {
                graded.add(new Graded(c, outcomes, findings));
            }
        }
        return graded;
    }

    /**
     * Catch rates on planted cases by who wrote the case: "hand" (hand-written), "other" (another model) and
     * "own" (the reviewer's own model, which may recognise its work). Reviewer names match the plants' author lines,
     * apart from a suffix for where the model ran ("-cf" for Cloudflare, "-agent" for Claude Code).
     */
    static Map<String, Rate> byAuthor(String reviewer, List<Graded> graded) {
        List<Graded> planted = graded.stream().filter(g -> !g.benchCase().clean()).toList();
        String model = model(reviewer);
        Map<String, Rate> rates = new LinkedHashMap<>();
        rates.put("hand", rate(planted.stream().filter(g -> g.benchCase().author().equals(Plant.HAND)).toList(), false));
        rates.put("other", rate(planted.stream().filter(g -> !g.benchCase().author().equals(Plant.HAND)
                && !model(g.benchCase().author()).equals(model)).toList(), false));
        rates.put("own", rate(planted.stream().filter(g -> model(g.benchCase().author()).equals(model)).toList(), false));
        return rates;
    }

    /** The model behind a reviewer or author name, without where it ran. */
    static String model(String name) {
        return name.replaceAll("-(cf|agent)$", "");
    }

    /** "AI", or "AI via Claude Code" for a reviewer answered through `claude -p` rather than a provider's API. */
    private String kind(String promptHash, String reviewer, List<Cases.Case> cases) {
        for (Cases.Case c : cases) {
            var record = store.read(promptHash, reviewer, c.id(), 1);
            if (record.isPresent()) {
                return record.get().path("provider").asString("").equals("claude-code") ? "AI via Claude Code" : "AI";
            }
        }
        return "AI";
    }

    /** habit id -> {runs caught, runs saved}. */
    private static Map<String, int[]> perHabit(List<Graded> graded) {
        Map<String, int[]> counts = new TreeMap<>();
        for (Graded g : graded) {
            if (g.benchCase().clean()) {
                continue;
            }
            int[] c = counts.computeIfAbsent(g.benchCase().habit().id(), id -> new int[2]);
            c[0] += (int) g.runs().stream().filter(Grader::caught).count();
            c[1] += g.runs().size();
        }
        return counts;
    }

    /** Mean of per-case scores with a 95% bootstrap range; for clean cases, the rate of false alarms. */
    static Rate rate(List<Graded> graded, boolean falseAlarmRate) {
        return bootstrap(graded.stream().mapToDouble(Graded::score).filter(score -> !Double.isNaN(score))
                .map(score -> falseAlarmRate ? 1 - score : score).toArray());
    }

    /** Like the catch rate, but counting the right method with any type of problem. */
    static Rate placeRate(List<Graded> graded) {
        return bootstrap(graded.stream().mapToDouble(Graded::placeScore).filter(score -> !Double.isNaN(score)).toArray());
    }

    private static Rate bootstrap(double[] scores) {
        if (scores.length == 0) {
            return new Rate(0, 0, 0, 0);
        }
        double mean = Arrays.stream(scores).average().orElse(0);
        Random random = new Random(42);
        double[] means = new double[BOOTSTRAP];
        for (int b = 0; b < BOOTSTRAP; b++) {
            double sum = 0;
            for (int i = 0; i < scores.length; i++) {
                sum += scores[random.nextInt(scores.length)];
            }
            means[b] = sum / scores.length;
        }
        Arrays.sort(means);
        return new Rate(mean, means[(int) (BOOTSTRAP * 0.025)], means[(int) (BOOTSTRAP * 0.975) - 1], scores.length);
    }

    private static long count(List<Graded> graded, Grader.Outcome outcome) {
        return graded.stream().flatMap(g -> g.runs().stream()).filter(o -> o == outcome).count();
    }

    /** Every 4th graded planted run per reviewer (a fixed sample), with its findings, to check the grader by hand. */
    private static String handCheck(Map<String, List<Graded>> byReviewer) {
        StringBuilder md = new StringBuilder("# Hand check\n\nA fixed sample of graded answers on planted cases. For each, check"
                + " that the grade is what a careful person would give.\n\n");
        for (Map.Entry<String, List<Graded>> entry : byReviewer.entrySet()) {
            md.append("## ").append(entry.getKey()).append("\n\n");
            int index = 0;
            for (Graded g : entry.getValue()) {
                if (g.benchCase().clean()) {
                    continue;
                }
                for (int run = 0; run < g.runs().size(); run++) {
                    if (index++ % 4 != 0) {
                        continue;
                    }
                    md.append(String.format("- **%s run %d: %s.** Expected %s, type %s.%n", g.benchCase().id(), run + 1,
                            g.runs().get(run), g.benchCase().places(), g.benchCase().habit().benchmark().types()));
                    for (Finding finding : g.findings().get(run)) {
                        md.append(String.format("  - %s %s: %s%n", finding.type(), place(finding), oneLine(finding.why())));
                    }
                }
            }
            md.append('\n');
        }
        return md.toString();
    }

    private static String place(Finding finding) {
        return finding.file().replaceFirst("\\.java$", "") + "." + finding.method();
    }

    private static String oneLine(String text) {
        String line = text.replaceAll("\\s+", " ").strip();
        return line.length() > 220 ? line.substring(0, 220) + "..." : line;
    }
}
