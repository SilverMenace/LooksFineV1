package dev.looksfine.judge;

import dev.looksfine.habits.source.SourceTree;

import dev.looksfine.habits.apps.Apps;
import dev.looksfine.habits.kit.Report;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Throwaway containers for one job, on a private Docker network with no internet access:
 * a fresh Postgres, the app built from the submitted code, and the checker that tests and attacks it.
 *
 * Containers that run submitted code have a read-only root filesystem, a small tmpfs, no capabilities and
 * hard limits. Files go in and out through per-job volumes. Every container, volume and network carries the
 * label {@value #LABEL}, so {@link #removeLeftovers} can clean up after a crash. Nothing from the host is
 * mounted into any of them.
 */
public final class Sandbox implements AutoCloseable {

    static final String LABEL = "looksfine.run";

    private static final Duration SHORT = Duration.ofSeconds(60);
    static final Duration BUILD_TIMEOUT = Duration.ofMinutes(4);
    static final Duration CHECKER_TIMEOUT = Duration.ofMinutes(6);
    private static final Pattern TESTS_RUN = Pattern.compile(
            "Tests run: (\\d+), Failures: (\\d+), Errors: (\\d+), Skipped: (\\d+)\\s*$", Pattern.MULTILINE);
    private static final Pattern FAILED_TEST = Pattern.compile("^\\[ERROR]\\s{3}(\\w+)\\.(\\w+)", Pattern.MULTILINE);
    private static final Pattern COMPILE_ERROR = Pattern.compile(
            "^\\[ERROR] /work/(src/main/java/\\S+\\.java):\\[(\\d+),\\d+] (.*)$", Pattern.MULTILINE);

    private static final SecureRandom RANDOM = new SecureRandom();

    private final Docker docker;
    private final String app;
    private final String id;
    private final String network;
    private final Path scratch;
    private final List<String> containers = new ArrayList<>();
    private final List<String> volumes = new ArrayList<>();
    private int counter;

    /** Per-run secrets, made up fresh so nothing carries over between runs. */
    record Secrets(String dbPassword, String jwtSecret, String webhookSecret, String adminEmail, String adminPassword) {
        static Secrets random() {
            return new Secrets(token(16), token(32), token(24), "admin." + token(4) + "@mail.test", token(16));
        }
    }

    private Sandbox(Docker docker, String app, String id, Path scratch) {
        this.docker = docker;
        this.app = app;
        this.id = id;
        this.network = id + "-net";
        this.scratch = scratch;
    }

    /** A sandbox for the payments app, the default. */
    public static Sandbox open(Docker docker) {
        return open(docker, Apps.DEFAULT);
    }

    /** A sandbox for one sample app: its build image, and a checker that knows which app it's checking. */
    public static Sandbox open(Docker docker, String app) {
        String id = "lf-" + token(4);
        Path scratch;
        try {
            scratch = Files.createTempDirectory(id);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Sandbox sandbox = new Sandbox(docker, app, id, scratch);
        // --internal: no route out. inhibit_ipv4: the Docker host gets no address on this network, so code inside
        // can't reach services on the host itself (the self-test found the VM's SSH port reachable without it).
        docker.must(SHORT, "network", "create", "--internal", "-o", "com.docker.network.bridge.inhibit_ipv4=true",
                "--label", LABEL + "=" + id, sandbox.network);
        return sandbox;
    }

    /** Removes every container and network a previous, crashed job may have left behind. */
    public static int removeLeftovers(Docker docker) {
        int removed = 0;
        String containers = docker.must(SHORT, "ps", "-aq", "--filter", "label=" + LABEL);
        if (!containers.isBlank()) {
            List<String> args = new ArrayList<>(List.of("rm", "-f", "-v"));
            args.addAll(containers.lines().toList());
            docker.run(SHORT, args);
            removed += (int) containers.lines().count();
        }
        String volumes = docker.must(SHORT, "volume", "ls", "-q", "--filter", "label=" + LABEL);
        for (String volume : volumes.lines().filter(line -> !line.isBlank()).toList()) {
            docker.run(SHORT, "volume", "rm", "-f", volume);
            removed++;
        }
        String networks = docker.must(SHORT, "network", "ls", "-q", "--filter", "label=" + LABEL);
        for (String net : networks.lines().filter(line -> !line.isBlank()).toList()) {
            docker.run(SHORT, "network", "rm", net);
            removed++;
        }
        return removed;
    }

    /** Compiles the source tree and runs the project's own JUnit tests against a fresh database. */
    BuildResult build(SourceTree tree) {
        return build(tree, false);
    }

    /** Like {@link #build}, but also runs the slow parallel tests (JUnit tag "concurrency"). */
    BuildResult buildWithAllTests(SourceTree tree) {
        return build(tree, true);
    }

    private BuildResult build(SourceTree tree, boolean includeSlowTests) {
        Secrets secrets = Secrets.random();
        String db = startDatabase(secrets, true);
        String name = name("build");
        String sources = volume("src");
        String artifact = cappedVolume("out", "200m");
        Path source = scratch.resolve(name);
        tree.writeTo(source);
        load(sources, source, "/src");

        Docker.Result result = docker.run(BUILD_TIMEOUT, withLimits(List.of("run", "--name", name, "--network", network,
                "--read-only", "--tmpfs", "/tmp:rw,exec,size=1g,uid=10001,gid=10001",
                "-v", sources + ":/src:ro", "-v", artifact + ":/out",
                "-e", "TEST_DB_URL=jdbc:postgresql://db:5432/app_test",
                "-e", "DB_USER=app", "-e", "DB_PASSWORD=" + secrets.dbPassword(),
                "-e", "INCLUDE_SLOW_TESTS=" + (includeSlowTests ? "1" : "0")),
                "2g", "2", "512", Images.build(app)));
        containers.add(name);
        boolean outOfMemory = oomKilled(name);
        remove(name);
        remove(db);

        String log = result.output();
        if (result.timedOut()) {
            return new BuildResult(false, false, 0, 0, List.of("The build took longer than "
                    + BUILD_TIMEOUT.toMinutes() + " minutes and was stopped."), null, log, true);
        }
        if (outOfMemory) {
            return new BuildResult(true, false, 0, 0, List.of("The build ran out of memory (the limit is 2 GB) and was stopped."),
                    null, log, false);
        }
        if (result.exitCode() == 10) {
            return new BuildResult(false, false, 0, 0, compileErrors(log), null, log, false);
        }
        Matcher totals = TESTS_RUN.matcher(log);
        int run = 0;
        int failed = 0;
        while (totals.find()) {
            run = Integer.parseInt(totals.group(1));
            failed = Integer.parseInt(totals.group(2)) + Integer.parseInt(totals.group(3));
        }
        if (result.exitCode() != 0) {
            List<String> failures = new ArrayList<>();
            Matcher test = FAILED_TEST.matcher(log);
            while (test.find()) {
                String failure = test.group(1) + "." + test.group(2);
                if (!failures.contains(failure)) {
                    failures.add(failure);
                }
            }
            if (failures.isEmpty()) {
                failures.add("The build failed (exit code " + result.exitCode() + ")");
            }
            // Name the cause when it's the sandbox's limits, not a normal test failure.
            if (log.contains("No space left on device")) {
                failures.addFirst("Your code filled up the sandbox's disk space (1 GB for the build, 200 MB for the app) and the build stopped.");
            } else if (log.contains("OutOfMemoryError")) {
                failures.addFirst("Your code ran out of memory while the tests were running.");
            } else if (log.contains("unable to create native thread") || log.contains("Resource temporarily unavailable")
                    || log.contains("error=11,")) {
                failures.addFirst("Your code started too many processes or threads (the sandbox allows "
                        + 512 + ").");
            }
            return new BuildResult(true, false, run, Math.max(failed, failures.size()), failures, null, log, false);
        }
        return new BuildResult(true, true, run, 0, List.of(), artifact, log, false);
    }

    /**
     * Runs a benchmark scanner image over a source tree: the sources go in read-only at /src, with no network
     * at all. Returns the container's output (the scanner prints its report between markers).
     */
    public Docker.Result scan(SourceTree tree, String image, Duration timeout) {
        String name = name("scan");
        String sources = volume("src");
        Path source = scratch.resolve(name);
        tree.writeTo(source);
        load(sources, source, "/src");
        containers.add(name);
        Docker.Result result = docker.run(timeout, withLimits(List.of("run", "--name", name, "--network", "none",
                "--read-only", "--tmpfs", "/tmp:rw,exec,size=1g,uid=10001,gid=10001", "-v", sources + ":/src:ro"),
                "3g", "2", "512", image));
        remove(name);
        docker.run(SHORT, "volume", "rm", "-f", sources);
        volumes.remove(sources);
        return result;
    }

    /**
     * Starts the app from a build's artifact volume against a fresh database and runs the checker against it.
     * {@code mode} is "full" or "attack:hNN".
     */
    RunOutcome check(String artifact, long seed, String mode) {
        Secrets secrets = Secrets.random();
        String db = startDatabase(secrets, false);
        String appContainer = name("app");
        docker.must(SHORT, withLimits(List.of("run", "-d", "--name", appContainer, "--network", network, "--network-alias", "app",
                "--read-only", "--tmpfs", "/tmp:rw,exec,size=64m,uid=10001,gid=10001",
                "-v", artifact + ":/app:ro",
                "-e", "DB_URL=jdbc:postgresql://db:5432/app",
                "-e", "DB_USER=app", "-e", "DB_PASSWORD=" + secrets.dbPassword(),
                "-e", "JWT_SECRET=" + secrets.jwtSecret(),
                "-e", "WEBHOOK_SECRET=" + secrets.webhookSecret(),
                "-e", "ADMIN_EMAIL=" + secrets.adminEmail(),
                "-e", "ADMIN_PASSWORD=" + secrets.adminPassword()),
                "768m", "1.5", "256", Images.RUNTIME).toArray(String[]::new));
        containers.add(appContainer);

        String checker = name("checker");
        containers.add(checker);
        Docker.Result result = docker.run(CHECKER_TIMEOUT, withLimits(List.of("run", "--name", checker,
                "--network", network, "--read-only", "--tmpfs", "/tmp:rw,size=64m",
                "-e", "APP=" + app, "-e", "SEED=" + seed, "-e", "CHECKER_MODE=" + mode,
                "-e", "WEBHOOK_SECRET=" + secrets.webhookSecret(),
                "-e", "ADMIN_EMAIL=" + secrets.adminEmail(), "-e", "ADMIN_PASSWORD=" + secrets.adminPassword(),
                "-e", "DB_USER=app", "-e", "DB_PASSWORD=" + secrets.dbPassword()),
                "512m", "1", "256", Images.CHECKER));
        String appLog = docker.run(SHORT, "logs", "--tail", "300", appContainer).output();
        boolean appOutOfMemory = oomKilled(appContainer);
        remove(checker);
        remove(appContainer);
        remove(db);

        Report report = parseReport(result);
        if (appOutOfMemory && report.appStarted()) {
            appLog = appLog + "\n(The app ran out of memory, limit 768 MB, and was stopped.)";
        }
        return new RunOutcome(report, appLog, result.timedOut());
    }

    record RunOutcome(Report report, String appLog, boolean timedOut) {
    }

    private Report parseReport(Docker.Result result) {
        String output = result.output();
        int begin = output.indexOf(Report.BEGIN);
        int end = output.indexOf(Report.END);
        if (begin < 0 || end < begin) {
            String why = result.timedOut() ? "The checks took too long and were stopped."
                    : "The checker didn't produce a report.";
            return new Report(0, false, why, List.of(), List.of());
        }
        String json = output.substring(begin + Report.BEGIN.length(), end).strip();
        return JsonMapper.builder().build().readValue(json, Report.class);
    }

    private String startDatabase(Secrets secrets, boolean withTestDatabase) {
        String name = name("db");
        docker.must(SHORT, "run", "-d", "--name", name, "--network", network, "--network-alias", "db",
                "--label", LABEL + "=" + id,
                "--user", "70:70", "--cap-drop", "ALL", "--security-opt", "no-new-privileges",
                "--memory", "512m", "--cpus", "1", "--pids-limit", "200",
                "--tmpfs", "/var/lib/postgresql:rw,size=512m,uid=70,gid=70,mode=0700",
                "-e", "POSTGRES_USER=app", "-e", "POSTGRES_PASSWORD=" + secrets.dbPassword(),
                "-e", "POSTGRES_DB=app", Images.POSTGRES);
        containers.add(name);
        Instant deadline = Instant.now().plusSeconds(60);
        while (true) {
            // Probing over TCP skips the temporary server the image runs during first-time setup.
            if (docker.run(SHORT, "exec", name, "pg_isready", "-q", "-h", "127.0.0.1", "-U", "app").ok()) {
                break;
            }
            if (Instant.now().isAfter(deadline)) {
                throw new IllegalStateException("The database didn't start");
            }
            sleep(300);
        }
        if (withTestDatabase) {
            docker.must(SHORT, "exec", name, "createdb", "-h", "127.0.0.1", "-U", "app", "app_test");
        }
        return name;
    }

    /** Settings every container that runs submitted code gets: non-root, no capabilities, hard limits. */
    private List<String> withLimits(List<String> start, String memory, String cpus, String pids, String image,
            String... command) {
        List<String> args = withLimits(start, memory, cpus, pids, image);
        args.addAll(List.of(command));
        return args;
    }

    private List<String> withLimits(List<String> start, String memory, String cpus, String pids, String image) {
        List<String> args = new ArrayList<>(start);
        args.addAll(List.of("--label", LABEL + "=" + id,
                "--user", "10001:10001", "--cap-drop", "ALL", "--security-opt", "no-new-privileges",
                "--memory", memory, "--memory-swap", memory, "--cpus", cpus, "--pids-limit", pids,
                "--log-driver", "json-file", "--log-opt", "max-size=5m",
                image));
        return args;
    }

    private static List<String> compileErrors(String log) {
        List<String> errors = new ArrayList<>();
        Matcher matcher = COMPILE_ERROR.matcher(log);
        while (matcher.find() && errors.size() < 15) {
            errors.add(matcher.group(1) + " line " + matcher.group(2) + ": " + matcher.group(3));
        }
        if (errors.isEmpty()) {
            errors.add("The code doesn't compile.");
        }
        return errors;
    }

    /** A Docker volume that lives only as long as this job: how files reach containers with read-only filesystems. */
    private String volume(String role) {
        String name = name(role);
        docker.must(SHORT, "volume", "create", "--label", LABEL + "=" + id, name);
        volumes.add(name);
        return name;
    }

    /**
     * A volume in memory with a hard size limit, so code writing into it can't fill the disk. A tmpfs volume
     * is emptied when no container has it mounted, so a do-nothing holder container keeps it mounted for
     * as long as this job lasts.
     */
    private String cappedVolume(String role, String size) {
        String name = name(role);
        docker.must(SHORT, "volume", "create", "--label", LABEL + "=" + id, "--driver", "local",
                "--opt", "type=tmpfs", "--opt", "device=tmpfs", "--opt", "o=size=" + size + ",uid=10001,gid=10001",
                name);
        volumes.add(name);
        String holder = name("holder");
        docker.must(SHORT, withLimits(List.of("run", "-d", "--name", holder, "--network", "none", "--read-only",
                "-v", name + ":/held:ro"), "16m", "0.1", "8", Images.RUNTIME, "sleep", "infinity").toArray(String[]::new));
        containers.add(holder);
        return name;
    }

    /** Copies a local folder into a volume, through a container that is created but never started. */
    private void load(String volume, Path folder, String mountPoint) {
        String loader = name("loader");
        docker.must(SHORT, "create", "--name", loader, "--label", LABEL + "=" + id, "-v", volume + ":" + mountPoint,
                Images.build(app));
        containers.add(loader);
        docker.must(SHORT, "cp", folder + "/.", loader + ":" + mountPoint);
        remove(loader);
    }

    private boolean oomKilled(String container) {
        return "true".equals(docker.run(SHORT, "inspect", "-f", "{{.State.OOMKilled}}", container).output().strip());
    }

    private String name(String role) {
        return id + "-" + role + "-" + (++counter);
    }

    private void remove(String container) {
        docker.run(SHORT, "rm", "-f", "-v", container);
        containers.remove(container);
    }

    @Override
    public void close() {
        for (String container : List.copyOf(containers)) {
            remove(container);
        }
        for (String volume : List.copyOf(volumes)) {
            docker.run(SHORT, "volume", "rm", "-f", volume);
        }
        docker.run(SHORT, "network", "rm", network);
        try (var files = Files.walk(scratch)) {
            files.sorted(java.util.Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        } catch (IOException ignored) {
            // Temp files inside the judge's own container; they go away with it.
        }
    }

    private static String token(int bytes) {
        byte[] value = new byte[bytes];
        RANDOM.nextBytes(value);
        return HexFormat.of().formatHex(value);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
