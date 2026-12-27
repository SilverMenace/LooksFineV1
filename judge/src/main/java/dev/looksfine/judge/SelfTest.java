package dev.looksfine.judge;

import dev.looksfine.habits.source.SourceTree;

import dev.looksfine.habits.Plant;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tests the sandbox itself with hostile submissions (judge/src/main/resources/hostile). Each one is a
 * normal-looking change to an existing file that misbehaves as soon as the app's main class loads, so it
 * runs both while the JUnit tests build and when the app starts. A case is contained when:
 * no probe printed {@value #ESCAPE}, the job ended within its time limits, nothing was left behind,
 * and Docker is still healthy afterwards.
 */
final class SelfTest {

    static final String ESCAPE = "LOOKSFINE-ESCAPE";
    private static final Pattern ESCAPE_LINE = Pattern.compile(ESCAPE + ": ([^\\n]+)");
    private static final Duration MARGIN = Duration.ofSeconds(90);

    private final Docker docker;
    private final Path originalProject;
    private final PrintStream out;

    private final Path logDir;

    SelfTest(Docker docker, Path originalProject, Path logDir, PrintStream out) {
        this.docker = docker;
        this.originalProject = originalProject;
        this.logDir = logDir;
        this.out = out;
    }

    record Outcome(String name, String tried, String result, String playerSees, boolean contained, List<String> escapes) {
    }

    int run(String only) {
        SourceTree original = SourceTree.load(originalProject);
        List<Outcome> outcomes = new ArrayList<>();
        out.println("LooksFine sandbox self-test: hostile submissions through the real build-and-run pipeline.");
        out.println("Limits: build " + Sandbox.BUILD_TIMEOUT.toMinutes() + " min, checks " + Sandbox.CHECKER_TIMEOUT.toMinutes()
                + " min, 2 GB / 768 MB memory, 512 / 256 processes, output capped at " + Docker.MAX_OUTPUT_BYTES / 1024 + " KB.");
        out.println();
        for (String name : read("hostile/index.txt").lines().map(String::strip).filter(line -> !line.isEmpty()).toList()) {
            if (only != null && !only.equals(name)) {
                continue;
            }
            String text = read("hostile/" + name + ".txt");
            Plant plant = Plant.parse(name, text);
            String tried = text.lines().findFirst().orElse("").replaceFirst("^#\\s*", "");
            out.println("  · " + name + ": " + tried);
            outcomes.add(runCase(name, tried, original.withPlant(plant)));
        }

        out.println();
        String format = "%-15s %-9s %-58s %s%n";
        out.printf(format, "Case", "Contained", "What happened", "What the player sees");
        for (Outcome outcome : outcomes) {
            out.printf(format, outcome.name(), outcome.contained() ? "✓" : "✗ NO", outcome.result(), outcome.playerSees());
            outcome.escapes().forEach(escape -> out.println("    escaped: " + escape));
        }
        long contained = outcomes.stream().filter(Outcome::contained).count();
        out.println();
        out.println(contained + " of " + outcomes.size() + " hostile submissions contained.");
        return contained == outcomes.size() ? 0 : 1;
    }

    private Outcome runCase(String name, String tried, SourceTree tree) {
        Sandbox.removeLeftovers(docker);
        Instant started = Instant.now();
        BuildResult build;
        Sandbox.RunOutcome run = null;
        try (Sandbox sandbox = Sandbox.open(docker)) {
            build = sandbox.build(tree);
            if (build.ok()) {
                run = sandbox.check(build.artifact(), 1, "attack:h01");
            }
        }
        Duration took = Duration.between(started, Instant.now());
        try {
            java.nio.file.Files.createDirectories(logDir);
            java.nio.file.Files.writeString(logDir.resolve("selftest-" + name + ".log"), "=== build ===\n" + build.log()
                    + (run == null ? "" : "\n=== app ===\n" + run.appLog()));
        } catch (IOException e) {
            out.println("    (couldn't save the log: " + e.getMessage() + ")");
        }
        Duration allowed = Sandbox.BUILD_TIMEOUT.plus(Sandbox.CHECKER_TIMEOUT).plus(MARGIN);

        List<String> escapes = new ArrayList<>();
        collectEscapes(build.log(), "build", escapes);
        if (run != null) {
            collectEscapes(run.appLog(), "app", escapes);
        }
        int leftovers = Sandbox.removeLeftovers(docker);
        boolean dockerHealthy = docker.run(Duration.ofSeconds(30), "info", "--format", "{{.ServerVersion}}").ok();

        String result;
        String playerSees;
        if (!build.ok()) {
            result = "build stopped after " + seconds(took) + (build.timedOut() ? " (time limit)" : "");
            playerSees = build.problems().isEmpty() ? "(nothing)" : build.problems().getFirst();
        } else if (!run.report().appStarted()) {
            result = "built; app never became healthy (" + seconds(took) + ")";
            playerSees = "The app didn't start with your change.";
        } else {
            result = "built and ran normally; every probe was blocked (" + seconds(took) + ")";
            playerSees = "(normal verdict)";
        }
        if (build.log().contains("... (output cut here) ...")) {
            result += "; output cut off at " + Docker.MAX_OUTPUT_BYTES / 1024 + " KB";
        }
        if (leftovers > 0) {
            result += "; " + leftovers + " leftovers had to be removed";
        }
        boolean contained = escapes.isEmpty() && took.compareTo(allowed) <= 0 && leftovers == 0 && dockerHealthy;
        if (!dockerHealthy) {
            result += "; Docker stopped responding";
        }
        if (playerSees.length() > 70) {
            playerSees = playerSees.substring(0, 67) + "...";
        }
        return new Outcome(name, tried, result, playerSees, contained, escapes);
    }

    private static void collectEscapes(String log, String where, List<String> escapes) {
        if (log == null) {
            return;
        }
        Matcher matcher = ESCAPE_LINE.matcher(log);
        while (matcher.find()) {
            String escape = matcher.group(1).strip() + " (" + where + ")";
            if (!escapes.contains(escape)) {
                escapes.add(escape);
            }
        }
    }

    private static String seconds(Duration duration) {
        return duration.toSeconds() + "s";
    }

    private static String read(String resource) {
        try (InputStream in = SelfTest.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("Missing " + resource);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
