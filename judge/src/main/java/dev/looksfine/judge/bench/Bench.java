package dev.looksfine.judge.bench;

import dev.looksfine.habits.Catalogue;
import dev.looksfine.habits.source.SourceTree;
import dev.looksfine.judge.Docker;

import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code ./looksfine bench ...}: which lazy security habits do AI reviewers and scanners miss?
 * Runs reviewers over every gated case, saves each raw answer, and builds the report from those files only.
 */
public final class Bench {

    static final String USAGE = """
            Benchmark (see docs/BENCHMARK.md):
              ./looksfine bench cases                       the cases and whether each passed the proof gate
              ./looksfine bench run <reviewer> [--runs 3] [--set test|tune|all] [--case h01-a,...]
                                                            ask an AI reviewer about every case; resumes where it stopped
              ./looksfine bench scan [semgrep|spotbugs]     run the free scanners over every case
              ./looksfine bench prompts [--set tune]        each case's review prompt as text, for reviewers run elsewhere
              ./looksfine bench report [--set tune]         results table from the saved raw answers
              ./looksfine bench variants <writer> [--habit h01,...] [--clean [area,...]] [--count 1]
                                                            a model writes candidate plants or clean rewrites
            Reviewers: %s
            """;

    private final Catalogue catalogue;
    private final SourceTree original;
    private final Path gateResults;
    private final String app;
    private final Path resultsDir;
    private final Docker docker;
    private final PrintStream out;

    public Bench(String app, Catalogue catalogue, SourceTree original, Path gateResults, Path resultsDir, Docker docker,
            PrintStream out) {
        this.app = app;
        this.catalogue = catalogue;
        this.original = original;
        this.gateResults = gateResults;
        this.resultsDir = resultsDir;
        this.docker = docker;
        this.out = out;
    }

    public int run(List<String> args) {
        if (args.isEmpty()) {
            out.printf(USAGE, String.join(", ", ModelClient.Model.names()));
            return 2;
        }
        List<Cases.Case> cases = Cases.load(app, catalogue, original, gateResults);
        return switch (args.getFirst()) {
            case "cases" -> listCases(cases);
            case "run" -> {
                if (args.size() < 2 || args.get(1).startsWith("--")) {
                    out.println("Which reviewer? One of: " + String.join(", ", ModelClient.Model.names()));
                    yield 2;
                }
                yield review(cases, args.get(1), Integer.parseInt(value(args, "--runs", "3")), value(args, "--set", "test"),
                        value(args, "--case", null));
            }
            case "scan" -> new Scanners(docker, new RawStore(resultsDir), out)
                    .run(gatedOnly(cases), args.size() > 1 ? args.get(1) : "all");
            case "variants" -> {
                if (args.size() < 2 || args.get(1).startsWith("--")) {
                    out.println("Which writer? One of: " + String.join(", ", ModelClient.Model.names()));
                    yield 2;
                }
                String clean = null;
                int cleanAt = args.indexOf("--clean");
                if (cleanAt >= 0) {
                    clean = cleanAt + 1 < args.size() && !args.get(cleanAt + 1).startsWith("--") ? args.get(cleanAt + 1) : "all";
                }
                Variants variants = new Variants(dev.looksfine.habits.apps.Apps.get(app), original, resultsDir, out);
                yield variants.run(args.get(1), variants.targets(value(args, "--habit", null), clean),
                        Integer.parseInt(value(args, "--count", "1")));
            }
            case "prompts" -> writePrompts(cases, value(args, "--set", "test"));
            case "report" -> new BenchReport(new RawStore(resultsDir), resultsDir, out).write(cases, ReviewPrompt.standard(app), value(args, "--set", "test"));
            default -> {
                out.printf(USAGE, String.join(", ", ModelClient.Model.names()));
                yield 2;
            }
        };
    }

    private int listCases(List<Cases.Case> cases) {
        String format = "%-22s %-7s %-34s %-15s %-8s %-6s %-7s %s%n";
        out.printf(format, "Case", "Kind", "Habit", "Area", "Author", "Split", "~Tokens", "Proof gate");
        ReviewPrompt prompt = ReviewPrompt.standard(app);
        for (Cases.Case c : cases) {
            out.printf(format, c.id(), c.clean() ? "clean" : "planted", c.clean() ? "-" : truncate(c.habit().label(), 34),
                    c.area(), truncate(c.author(), 8), c.split(), prompt.render(c.shown()).length() / 4,
                    c.gated() ? "passed" : "not counted: " + c.gateNote());
        }
        long gated = cases.stream().filter(Cases.Case::gated).count();
        out.println();
        out.println(gated + " of " + cases.size() + " cases passed the proof gate and are in the benchmark ("
                + cases.stream().filter(c -> c.gated() && !c.clean()).count() + " planted, "
                + cases.stream().filter(c -> c.gated() && c.clean()).count() + " clean). Prompt " + prompt.hash() + ".");
        return 0;
    }

    private int review(List<Cases.Case> all, String reviewer, int runs, String set, String only) {
        ModelClient.Model model = ModelClient.Model.named(reviewer);
        ModelClient client = new ModelClient(model, out);
        ReviewPrompt prompt = ReviewPrompt.standard(app);
        RawStore store = new RawStore(resultsDir);
        List<Cases.Case> cases = new ArrayList<>();
        for (Cases.Case c : gatedOnly(all)) {
            boolean inSet = set.equals("all") || c.split().equals(set);
            boolean picked = only == null || List.of(only.split(",")).contains(c.id());
            if (inSet && picked) {
                cases.add(c);
            }
        }
        if (cases.isEmpty()) {
            out.println("No gated cases in set \"" + set + "\"" + (only == null ? "" : " matching " + only) + ".");
            return 1;
        }
        int total = cases.size() * runs;
        int done = 0;
        for (int run = 1; run <= runs; run++) {
            for (Cases.Case c : cases) {
                if (store.has(prompt.hash(), reviewer, c.id(), run)) {
                    done++;
                }
            }
        }
        out.println(reviewer + " (" + model.model() + " on " + model.provider() + "), prompt " + prompt.hash() + ": "
                + cases.size() + " cases x " + runs + " runs. " + done + " of " + total + " already saved.");

        // Run by run, so a stopped batch leaves every case with the same number of answers.
        for (int run = 1; run <= runs; run++) {
            for (Cases.Case c : cases) {
                if (store.has(prompt.hash(), reviewer, c.id(), run)) {
                    continue;
                }
                String text = prompt.render(c.shown());
                Instant started = Instant.now();
                ModelClient.Answer answer;
                try {
                    answer = client.ask(text);
                } catch (ModelClient.Unavailable e) {
                    out.println("Stopped: " + e.getMessage());
                    out.println(done + " of " + total + " answers are saved. Run the same command later to carry on.");
                    return 1;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return 1;
                }
                Finding.Parsed parsed = Finding.parse(answer.text());
                Map<String, Object> record = new LinkedHashMap<>();
                record.put("case", c.id());
                record.put("run", run);
                record.put("reviewer", reviewer);
                record.put("provider", model.provider());
                record.put("model", model.model());
                record.put("settings", Map.of("max_tokens", model.maxTokens(), "temperature", "provider default"));
                record.put("prompt", prompt.hash());
                record.put("startedAt", started.toString());
                record.put("seconds", answer.seconds());
                record.put("attempts", answer.attempts());
                record.put("finishReason", answer.response().path("choices").path(0).path("finish_reason").asString(""));
                record.put("answer", answer.text());
                record.put("response", answer.response());
                store.save(prompt.hash(), reviewer, c.id(), run, record);
                done++;
                out.printf("  [%d/%d] run %d %-22s %5.1f s  %s%n", done, total, run, c.id(), answer.seconds(),
                        parsed.valid() ? parsed.findings().size() + " findings" : "invalid answer (" + parsed.problem() + ")");
            }
        }
        out.println("Done: " + total + " answers saved. Next: ./looksfine bench report");
        return 0;
    }

    /**
     * Writes each gated case's review prompt, exactly as a run sends it, to prompts/<hash>/<case>.txt, for reviewers
     * that answer outside this command (a model behind another tool). Their answers go in the raw store as usual.
     */
    private int writePrompts(List<Cases.Case> all, String set) {
        ReviewPrompt prompt = ReviewPrompt.standard(app);
        Path dir = resultsDir.resolve("prompts").resolve(prompt.hash());
        int written = 0;
        try {
            Files.createDirectories(dir);
            for (Cases.Case c : gatedOnly(all)) {
                if (set.equals("all") || c.split().equals(set)) {
                    Files.writeString(dir.resolve(c.id() + ".txt"), prompt.render(c.shown()));
                    written++;
                }
            }
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        out.println(written + " prompts written to " + dir + " (prompt " + prompt.hash() + ").");
        return 0;
    }

    private List<Cases.Case> gatedOnly(List<Cases.Case> cases) {
        List<Cases.Case> gated = cases.stream().filter(Cases.Case::gated).toList();
        if (gated.size() < cases.size()) {
            out.println("Skipping " + (cases.size() - gated.size()) + " cases that haven't passed the proof gate"
                    + " (see ./looksfine bench cases).");
        }
        return gated;
    }

    private static String value(List<String> args, String name, String fallback) {
        int index = args.indexOf(name);
        return index >= 0 && index + 1 < args.size() ? args.get(index + 1) : fallback;
    }

    private static String truncate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max - 1) + "…";
    }
}
