package dev.looksfine.judge;

import dev.looksfine.habits.source.SourceTree;

import dev.looksfine.habits.apps.Apps;
import dev.looksfine.habits.apps.SampleApp;

import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The looksfine command line. Runs inside its own container (see the ./looksfine script), with the
 * Docker socket, the rounds folder and a state volume. Paths can be overridden for development.
 */
public final class Main {

    private static final String USAGE = """
            LooksFine: find the security holes in code that passes its tests.

            Every command works on the payments app unless you add --app clinic. Each app keeps its own
            current round, so add --app clinic to hint, check, status and results in a clinic round too.

            Playing:
              ./looksfine play <number>          start a guided round for that challenge
              ./looksfine play <number> --hunt   start a hunt round (no clues about what's wrong)
              ./looksfine play --hunt --clean    a hunt round that may have nothing wrong at all
              ./looksfine hint                   next hint (three per round)
              ./looksfine check                  say where the hole is and test your fix
              ./looksfine check --file F.java --method m --why "..."   the same, without the questions
              ./looksfine check --nothing-wrong  hunt mode: you think there is no hole
              ./looksfine status                 current round, time and hints
              ./looksfine reveal                 give up and see the answer
              ./looksfine results                save a results table to send back

            Building LooksFine:
              ./looksfine setup                  build the images (needs internet, once)
              ./looksfine gate [--runs 3] [--habit h01|clean]   proof gate table for the catalogue
              ./looksfine gate --extra /bench-results/variants   gate candidate variants a model wrote
              ./looksfine test-app               the app's JUnit tests, including the slow parallel and safety ones
              ./looksfine selftest [--case name] hostile submissions against the sandbox
              ./looksfine cleanup                remove leftover LooksFine containers and networks

            Benchmark:
              ./looksfine bench                  cases, run <reviewer>, scan, report (see docs/BENCHMARK.md)
            """;

    public static void main(String[] args) {
        PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        System.exit(run(args, out));
    }

    static int run(String[] args, PrintStream out) {
        if (args.length == 0 || args[0].equals("help") || args[0].equals("--help")) {
            out.print(USAGE);
            return args.length == 0 ? 2 : 0;
        }
        Options options = new Options(args);
        SampleApp<?> app;
        try {
            app = Apps.get(options.value("--app"));
        } catch (IllegalArgumentException e) {
            out.println(e.getMessage());
            return 2;
        }
        // LOOKSFINE_TARGET points at one app's folder (for development); otherwise each app is under /opt/looksfine/target.
        Path original = System.getenv("LOOKSFINE_TARGET") != null && app.id().equals(Apps.DEFAULT)
                ? Path.of(System.getenv("LOOKSFINE_TARGET"))
                : Path.of(env("LOOKSFINE_TARGETS", "/opt/looksfine/target")).resolve(app.id());
        Path rounds = Path.of(env("LOOKSFINE_ROUNDS", "/rounds"));
        // One command-line round per app at a time; payments keeps the original file name.
        Path state = Path.of(env("LOOKSFINE_STATE", "/state"))
                .resolve(app.id().equals(Apps.DEFAULT) ? "game.json" : "game-" + app.id() + ".json");
        // Gate results for apps other than payments go in their own folder, so payments' latest.json stays payments'.
        Path gateResults = Path.of(env("LOOKSFINE_GATE_RESULTS", "/gate-results"));
        if (!app.id().equals(Apps.DEFAULT)) {
            gateResults = gateResults.resolve(app.id());
        }
        boolean interactive = System.console() != null || "1".equals(System.getenv("LOOKSFINE_TTY"));
        Docker docker = new Docker();

        boolean usesSandbox = List.of("play", "check", "gate", "test-app", "selftest", "cleanup").contains(args[0])
                || (args[0].equals("bench") && args.length > 1 && args[1].equals("scan"));
        JobLock lock = null;
        java.util.concurrent.atomic.AtomicBoolean jobDone = new java.util.concurrent.atomic.AtomicBoolean(false);
        if (usesSandbox) {
            lock = JobLock.tryAcquire(state.getParent());
            if (lock == null) {
                out.println("Another LooksFine job is running (a check, a round setup or the gate). Wait for it to finish.");
                return 1;
            }
            // Ctrl-C mid-job: remove this job's containers right away instead of on the next run.
            // The flag stops the hook from touching a job that started after this one finished normally.
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                if (!jobDone.get()) {
                    Sandbox.removeLeftovers(docker);
                }
            }));
        }

        try {
            return switch (args[0]) {
                case "play" -> game(docker, app, original, rounds, state, out, interactive)
                        .play(options.number(), options.flag("--hunt"), options.flag("--clean"));
                case "hint" -> game(docker, app, original, rounds, state, out, interactive).hint();
                case "check" -> game(docker, app, original, rounds, state, out, interactive).check(
                        options.flag("--nothing-wrong"), options.value("--file"), options.value("--method"),
                        options.value("--why"));
                case "reveal" -> game(docker, app, original, rounds, state, out, interactive).reveal();
                case "status" -> game(docker, app, original, rounds, state, out, interactive).status();
                case "results" -> game(docker, app, original, rounds, state, out, interactive).results();
                case "gate" -> new ProofGate(docker, app, original, gateResults, out)
                        .run(Integer.parseInt(options.valueOr("--runs", "3")), options.value("--habit"),
                                options.value("--extra") == null ? null : Path.of(options.value("--extra")));
                case "test-app" -> testApp(docker, app, original, out);
                case "worker" -> new Worker(docker, allApps(), allOriginals(), state.getParent(),
                        env("LOOKSFINE_DB_URL", "jdbc:postgresql://looksfine-db:5432/looksfine"),
                        env("LOOKSFINE_DB_USER", "looksfine"), env("LOOKSFINE_DB_PASSWORD", ""), out).run();
                case "bench" -> new dev.looksfine.judge.bench.Bench(app.id(), app.catalogue(), SourceTree.load(original), gateResults,
                        benchResults(app), docker, out)
                        .run(withoutAppOption(List.of(args).subList(1, args.length)));
                case "selftest" -> new SelfTest(docker, original, gateResults, out).run(options.value("--case"));
                case "cleanup" -> {
                    int removed = Sandbox.removeLeftovers(docker);
                    out.println(removed == 0 ? "Nothing to clean up." : "Removed " + removed + " leftover containers and networks.");
                    yield 0;
                }
                default -> {
                    out.println("Unknown command: " + args[0]);
                    out.print(USAGE);
                    yield 2;
                }
            };
        } catch (IllegalStateException | java.io.UncheckedIOException e) {
            out.println("Something went wrong: " + e.getMessage());
            return 1;
        } finally {
            jobDone.set(true);
            if (lock != null) {
                try {
                    lock.close();
                } catch (java.io.IOException ignored) {
                    // Released by the operating system when the process exits anyway.
                }
            }
        }
    }

    private static Game game(Docker docker, SampleApp<?> app, Path original, Path rounds, Path state, PrintStream out,
            boolean interactive) {
        return new Game(docker, app, original, rounds, state, new Prompt(out, interactive), out);
    }

    private static int testApp(Docker docker, SampleApp<?> app, Path original, PrintStream out) {
        out.println("Running the " + app.id() + " app's JUnit tests (normal, parallel and safety) against a fresh Postgres...");
        Sandbox.removeLeftovers(docker);
        try (Sandbox sandbox = Sandbox.open(docker, app.id())) {
            BuildResult result = sandbox.buildWithAllTests(SourceTree.load(original));
            result.log().lines()
                    .filter(line -> line.contains("Tests run:") || line.contains("FAIL") || line.contains("BUILD"))
                    .forEach(out::println);
            return result.ok() ? 0 : 1;
        }
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    /** Minimal argument parsing: flags, "--name value" pairs, and one optional number. */
    private static java.util.Map<String, SampleApp<?>> allApps() {
        java.util.Map<String, SampleApp<?>> apps = new java.util.LinkedHashMap<>();
        Apps.all().forEach(app -> apps.put(app.id(), app));
        return apps;
    }

    /** Each app's original code, from its folder under LOOKSFINE_TARGETS. */
    private static java.util.Map<String, SourceTree> allOriginals() {
        java.util.Map<String, SourceTree> originals = new java.util.LinkedHashMap<>();
        for (SampleApp<?> app : Apps.all()) {
            originals.put(app.id(), SourceTree.load(Path.of(env("LOOKSFINE_TARGETS", "/opt/looksfine/target")).resolve(app.id())));
        }
        return originals;
    }

    /** Benchmark answers and reports: payments' in the folder itself (as before), other apps' in a subfolder. */
    private static Path benchResults(SampleApp<?> app) {
        Path base = Path.of(env("LOOKSFINE_BENCH_RESULTS", "/bench-results"));
        return app.id().equals(Apps.DEFAULT) ? base : base.resolve(app.id());
    }

    /** The arguments after the command, minus "--app name", which Main has already used. */
    private static List<String> withoutAppOption(List<String> args) {
        List<String> rest = new ArrayList<>(args);
        int index = rest.indexOf("--app");
        if (index >= 0) {
            rest.remove(index);
            if (index < rest.size()) {
                rest.remove(index);
            }
        }
        return rest;
    }

    private record Options(List<String> args) {
        Options(String[] raw) {
            this(new ArrayList<>(List.of(raw).subList(1, raw.length)));
        }

        boolean flag(String name) {
            return args.contains(name);
        }

        String value(String name) {
            int index = args.indexOf(name);
            return index >= 0 && index + 1 < args.size() ? args.get(index + 1) : null;
        }

        String valueOr(String name, String fallback) {
            String value = value(name);
            return value == null ? fallback : value;
        }

        Integer number() {
            for (int i = 0; i < args.size(); i++) {
                boolean isValueOfOption = i > 0 && args.get(i - 1).startsWith("--") && !args.get(i - 1).equals("--hunt")
                        && !args.get(i - 1).equals("--clean");
                if (!isValueOfOption && args.get(i).matches("\\d{1,3}")) {
                    return Integer.parseInt(args.get(i));
                }
            }
            return null;
        }
    }
}
