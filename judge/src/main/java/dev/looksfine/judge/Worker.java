package dev.looksfine.judge;

import dev.looksfine.habits.Catalogue;
import dev.looksfine.habits.Habit;
import dev.looksfine.habits.Plant;
import dev.looksfine.habits.Scoring;
import dev.looksfine.habits.attacks.Attack;
import dev.looksfine.habits.attacks.AttackResult;
import dev.looksfine.habits.apps.SampleApp;
import dev.looksfine.habits.source.SourceTree;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.io.PrintStream;
import java.net.InetAddress;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * The judge as a long-running service. It takes jobs from the platform's Postgres "jobs" table, runs them
 * in a sandbox, and writes the result back. Crash safety:
 * <ul>
 *   <li>A job is claimed with {@code FOR UPDATE SKIP LOCKED} and a lease ({@code locked_until}) that a
 *       heartbeat keeps extending. If this process dies, the lease runs out and the job is claimed again.</li>
 *   <li>All results of a job are written in one transaction, and only while this worker still owns the job.</li>
 *   <li>Verdicts and scores have one-row-per-key primary keys and are inserted with ON CONFLICT DO NOTHING,
 *       so even if a job somehow runs twice, it never records or scores twice.</li>
 *   <li>A job that fails {@value #MAX_ATTEMPTS} times is marked FAILED instead of retrying forever.</li>
 * </ul>
 */
final class Worker {

    static final int MAX_ATTEMPTS = 3;
    private static final int LEASE_SECONDS = 60;
    private static final int HEARTBEAT_SECONDS = 15;
    private static final TypeReference<Map<String, String>> FILES = new TypeReference<>() {
    };

    private final Docker docker;
    /** Every sample app this judge can build, and each one's original code. A round says which it's on. */
    private final Map<String, SampleApp<?>> apps;
    private final Map<String, SourceTree> originals;
    private final Path stateDir;
    private final String dbUrl;
    private final String dbUser;
    private final String dbPassword;
    private final PrintStream out;
    private final String workerId;
    private final JsonMapper json = JsonMapper.builder().build();
    private final Scoring scoring = new Scoring();
    private final SecureRandom random = new SecureRandom();

    Worker(Docker docker, Map<String, SampleApp<?>> apps, Map<String, SourceTree> originals, Path stateDir, String dbUrl,
            String dbUser, String dbPassword, PrintStream out) {
        this.docker = docker;
        this.apps = Map.copyOf(apps);
        this.originals = Map.copyOf(originals);
        this.stateDir = stateDir;
        this.dbUrl = dbUrl;
        this.dbUser = dbUser;
        this.dbPassword = dbPassword;
        this.out = out;
        String host;
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (java.net.UnknownHostException e) {
            host = "judge";
        }
        this.workerId = host + "-" + ProcessHandle.current().pid() + "-" + Integer.toHexString(random.nextInt());
    }

    record Job(long id, String kind, long roundId, Long submissionId, int attempts) {
    }

    int run() {
        log("Judge worker " + workerId + " started. Waiting for jobs.");
        while (true) {
            try (Connection db = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
                loop(db);
            } catch (SQLException e) {
                log("Database unavailable (" + e.getMessage() + "), retrying in 5s");
                sleep(5000);
            }
        }
    }

    private void loop(Connection db) throws SQLException {
        while (true) {
            if (!runOneJob(db)) {
                sleep(1000);
            }
        }
    }

    /** Claims and runs one job if there is one and nothing else is using the sandbox. Returns false if idle. */
    private boolean runOneJob(Connection db) throws SQLException {
        // One job at a time on this machine, and never while the CLI is running the gate or a check.
        try (JobLock lock = JobLock.tryAcquire(stateDir)) {
            if (lock == null) {
                return false;
            }
            Job job = claim(db);
            if (job == null) {
                return false;
            }
            process(db, job);
            return true;
        } catch (java.io.IOException e) {
            log("Lock problem: " + e);
            return false;
        }
    }

    private Job claim(Connection db) throws SQLException {
        String sql = """
                update jobs set status = 'RUNNING', attempts = attempts + 1, locked_by = ?,
                       locked_until = now() + make_interval(secs => ?), stage = 'Starting', updated_at = now()
                where id = (
                    select id from jobs
                    where status = 'QUEUED' or (status = 'RUNNING' and locked_until < now())
                    order by id
                    limit 1
                    for update skip locked)
                returning id, kind, round_id, submission_id, attempts""";
        try (PreparedStatement statement = db.prepareStatement(sql)) {
            statement.setString(1, workerId);
            statement.setInt(2, LEASE_SECONDS);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                long submission = rs.getLong("submission_id");
                return new Job(rs.getLong("id"), rs.getString("kind"), rs.getLong("round_id"),
                        rs.wasNull() ? null : submission, rs.getInt("attempts"));
            }
        }
    }

    private void process(Connection db, Job job) throws SQLException {
        log("Job " + job.id() + " (" + job.kind() + ", round " + job.roundId() + ", attempt " + job.attempts() + ")");
        if (job.attempts() > MAX_ATTEMPTS) {
            giveUp(db, job, "Tried " + MAX_ATTEMPTS + " times without finishing");
            return;
        }
        // Whatever a crashed attempt left running is removed before this one starts.
        Sandbox.removeLeftovers(docker);
        ScheduledExecutorService heartbeat = Executors.newSingleThreadScheduledExecutor();
        try (Connection beat = DriverManager.getConnection(dbUrl, dbUser, dbPassword)) {
            heartbeat.scheduleAtFixedRate(() -> extendLease(beat, job), HEARTBEAT_SECONDS, HEARTBEAT_SECONDS, TimeUnit.SECONDS);
            if (job.kind().equals("SETUP")) {
                setUp(db, job);
            } else {
                check(db, job);
            }
        } catch (RuntimeException e) {
            log("Job " + job.id() + " failed: " + e);
            requeue(db, job, e.toString());
        } finally {
            heartbeat.shutdownNow();
        }
    }

    // ------------------------------------------------------------------ setting up a round

    private void setUp(Connection db, Job job) throws SQLException {
        String appId;
        String habitId;
        String plantId;
        try (PreparedStatement statement = db.prepareStatement("select app, habit_id, plant_id from rounds where id = ?")) {
            statement.setLong(1, job.roundId());
            try (ResultSet rs = statement.executeQuery()) {
                rs.next();
                appId = rs.getString(1);
                habitId = rs.getString(2);
                plantId = rs.getString(3);
            }
        }
        SampleApp<?> app = app(appId);
        boolean clean = plantId == null;
        SourceTree tree = clean ? originals.get(appId) : originals.get(appId).withPlant(plant(app, plantId));
        String story = null;
        String evidence = "[]";
        try (Sandbox sandbox = Sandbox.open(docker, app.id())) {
            stage(db, job, "Building the app for your round");
            BuildResult build = sandbox.build(tree);
            if (!build.ok()) {
                throw new IllegalStateException("The round's own code didn't build: " + build.problems());
            }
            // A clean round runs an attack too, so setting it up takes as long as a planted one.
            String attackHabit = clean ? app.attackedHabits().get(random.nextInt(app.attackedHabits().size())) : habitId;
            stage(db, job, "Running it once");
            Sandbox.RunOutcome run = sandbox.check(build.artifact(), random.nextLong(), "attack:" + attackHabit);
            AttackResult standard = run.report().attacks().stream()
                    .filter(attack -> attack.variant() == Attack.Variant.STANDARD).findFirst().orElse(null);
            if (!clean) {
                if (standard == null || !standard.exploited()) {
                    throw new IllegalStateException("The planted attack didn't work while setting up");
                }
                story = standard.story();
                evidence = json.writeValueAsString(standard.evidence());
            }
        }
        db.setAutoCommit(false);
        try {
            try (PreparedStatement statement = db.prepareStatement("""
                    update rounds set story = ?, planted_evidence = ?, status = 'READY', started_at = now()
                    where id = ? and status = 'SETTING_UP'""")) {
                statement.setString(1, story);
                statement.setString(2, evidence);
                statement.setLong(3, job.roundId());
                statement.executeUpdate();
            }
            completeOrRollback(db, job, "Ready");
        } finally {
            db.setAutoCommit(true);
        }
    }

    // ------------------------------------------------------------------ checking a fix

    private record RoundFacts(String app, String habitId, String plantId, String mode, int hintsUsed, int wrongNothing,
            Instant startedAt, long playerId) {
    }

    private void check(Connection db, Job job) throws SQLException {
        Map<String, String> files;
        try (PreparedStatement statement = db.prepareStatement("select files from submissions where id = ?")) {
            statement.setLong(1, job.submissionId());
            try (ResultSet rs = statement.executeQuery()) {
                rs.next();
                files = json.readValue(rs.getString(1), FILES);
            }
        }
        RoundFacts round = roundFacts(db, job.roundId());
        SampleApp<?> app = app(round.app());
        SourceTree original = originals.get(round.app());
        boolean clean = round.plantId() == null;
        SourceTree given = clean ? original : original.withPlant(plant(app, round.plantId()));
        // The platform checked the paths already; the judge checks again and trusts nothing it receives.
        SourceTree.Submission submission = given.withEdits(files);

        Verdict verdict;
        String report = null;
        if (!submission.valid()) {
            verdict = Verdict.invalid(submission.problems());
        } else {
            try (Sandbox sandbox = Sandbox.open(docker, app.id())) {
                stage(db, job, "Building your code and running the project's tests");
                BuildResult build = sandbox.build(submission.tree());
                Sandbox.RunOutcome run = null;
                if (build.ok()) {
                    stage(db, job, "Starting the app, checking every feature, then attacking it");
                    run = sandbox.check(build.artifact(), random.nextLong(), "full");
                    report = json.writeValueAsString(run.report());
                }
                verdict = clean ? Verdict.forCleanRound(build, run) : Verdict.of(round.habitId(), build, run);
            }
        }

        db.setAutoCommit(false);
        try {
            try (PreparedStatement statement = db.prepareStatement("""
                    insert into verdicts (submission_id, passed, headline, details, evidence, report)
                    values (?, ?, ?, ?, ?, ?) on conflict (submission_id) do nothing""")) {
                statement.setLong(1, job.submissionId());
                statement.setBoolean(2, verdict.passed());
                statement.setString(3, verdict.headline());
                statement.setString(4, json.writeValueAsString(verdict.details()));
                statement.setString(5, json.writeValueAsString(verdict.attackEvidence()));
                statement.setString(6, report);
                statement.executeUpdate();
            }
            if (clean && submission.valid()) {
                if (finishRound(db, job.roundId(), "CLEAN_FALSE_CLAIM")) {
                    saveScore(db, job.roundId(), round.playerId(), scoring.cleanFalseClaim());
                }
            } else if (verdict.passed()) {
                if (finishRound(db, job.roundId(), "FIXED")) {
                    Habit habit = app.catalogue().habit(round.habitId()).orElseThrow();
                    Duration time = Duration.between(round.startedAt(), Instant.now());
                    saveScore(db, job.roundId(), round.playerId(), scoring.fixed(habit.level(), round.mode().equals("HUNT"),
                            firstMarkCorrect(db, job.roundId()), round.hintsUsed(), time, round.wrongNothing()));
                }
            }
            completeOrRollback(db, job, verdict.passed() ? "Passed" : "Didn't pass");
        } finally {
            db.setAutoCommit(true);
        }
        log("Job " + job.id() + ": " + verdict.headline());
    }

    private RoundFacts roundFacts(Connection db, long roundId) throws SQLException {
        try (PreparedStatement statement = db.prepareStatement("""
                select app, habit_id, plant_id, mode, hints_used, wrong_nothing, started_at, player_id from rounds where id = ?""")) {
            statement.setLong(1, roundId);
            try (ResultSet rs = statement.executeQuery()) {
                rs.next();
                Timestamp started = rs.getTimestamp("started_at");
                return new RoundFacts(rs.getString("app"), rs.getString("habit_id"), rs.getString("plant_id"), rs.getString("mode"),
                        rs.getInt("hints_used"), rs.getInt("wrong_nothing"),
                        started == null ? Instant.now() : started.toInstant(), rs.getLong("player_id"));
            }
        }
    }

    private boolean firstMarkCorrect(Connection db, long roundId) throws SQLException {
        try (PreparedStatement statement = db.prepareStatement("""
                select place_correct from submissions where round_id = ? and not nothing_wrong order by id limit 1""")) {
            statement.setLong(1, roundId);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() && rs.getBoolean(1);
            }
        }
    }

    private boolean finishRound(Connection db, long roundId, String outcome) throws SQLException {
        try (PreparedStatement statement = db.prepareStatement("""
                update rounds set status = 'FINISHED', outcome = ?, finished_at = now() where id = ? and status = 'READY'""")) {
            statement.setString(1, outcome);
            statement.setLong(2, roundId);
            return statement.executeUpdate() == 1;
        }
    }

    private void saveScore(Connection db, long roundId, long playerId, Scoring.Score score) throws SQLException {
        try (PreparedStatement statement = db.prepareStatement("""
                insert into scores (round_id, player_id, points, breakdown) values (?, ?, ?, ?)
                on conflict (round_id) do nothing""")) {
            statement.setLong(1, roundId);
            statement.setLong(2, playerId);
            statement.setInt(3, score.points());
            statement.setString(4, json.writeValueAsString(score.breakdown()));
            statement.executeUpdate();
        }
    }

    // ------------------------------------------------------------------ the job row

    /** Marks the job done in the open transaction and commits, unless another worker has taken it over. */
    private void completeOrRollback(Connection db, Job job, String stage) throws SQLException {
        try (PreparedStatement statement = db.prepareStatement("""
                update jobs set status = 'DONE', stage = ?, finished_at = now(), updated_at = now(), locked_until = null
                where id = ? and locked_by = ? and status = 'RUNNING'""")) {
            statement.setString(1, stage);
            statement.setLong(2, job.id());
            statement.setString(3, workerId);
            if (statement.executeUpdate() == 1) {
                db.commit();
            } else {
                db.rollback();
                log("Job " + job.id() + " was taken over by another worker; dropped this result");
            }
        }
    }

    private void stage(Connection db, Job job, String stage) throws SQLException {
        try (PreparedStatement statement = db.prepareStatement(
                "update jobs set stage = ?, updated_at = now() where id = ? and locked_by = ?")) {
            statement.setString(1, stage);
            statement.setLong(2, job.id());
            statement.setString(3, workerId);
            statement.executeUpdate();
        }
    }

    private void extendLease(Connection db, Job job) {
        try (PreparedStatement statement = db.prepareStatement("""
                update jobs set locked_until = now() + make_interval(secs => ?)
                where id = ? and locked_by = ? and status = 'RUNNING'""")) {
            statement.setInt(1, LEASE_SECONDS);
            statement.setLong(2, job.id());
            statement.setString(3, workerId);
            statement.executeUpdate();
        } catch (SQLException e) {
            log("Heartbeat failed: " + e.getMessage());
        }
    }

    /** Puts the job back in the queue, to be retried until it has had {@value #MAX_ATTEMPTS} attempts. */
    private void requeue(Connection db, Job job, String error) throws SQLException {
        if (job.attempts() >= MAX_ATTEMPTS) {
            giveUp(db, job, error);
            return;
        }
        try (PreparedStatement statement = db.prepareStatement("""
                update jobs set status = 'QUEUED', locked_by = null, locked_until = null, last_error = ?,
                       stage = 'Waiting to try again', updated_at = now()
                where id = ? and locked_by = ?""")) {
            statement.setString(1, error);
            statement.setLong(2, job.id());
            statement.setString(3, workerId);
            statement.executeUpdate();
        }
    }

    private void giveUp(Connection db, Job job, String error) throws SQLException {
        db.setAutoCommit(false);
        try {
            if (job.kind().equals("SETUP")) {
                try (PreparedStatement statement = db.prepareStatement(
                        "update rounds set status = 'BROKEN' where id = ? and status = 'SETTING_UP'")) {
                    statement.setLong(1, job.roundId());
                    statement.executeUpdate();
                }
            } else {
                try (PreparedStatement statement = db.prepareStatement("""
                        insert into verdicts (submission_id, passed, headline, details, evidence)
                        values (?, false, 'LooksFine couldn''t check this answer. That''s our fault, not yours: try again.', '[]', '[]')
                        on conflict (submission_id) do nothing""")) {
                    statement.setLong(1, job.submissionId());
                    statement.executeUpdate();
                }
            }
            try (PreparedStatement statement = db.prepareStatement("""
                    update jobs set status = 'FAILED', last_error = ?, stage = 'Failed', finished_at = now(),
                           locked_until = null, updated_at = now() where id = ?""")) {
                statement.setString(1, error);
                statement.setLong(2, job.id());
                statement.executeUpdate();
            }
            db.commit();
        } finally {
            db.setAutoCommit(true);
        }
        log("Job " + job.id() + " gave up: " + error);
    }

    private SampleApp<?> app(String id) {
        SampleApp<?> app = apps.get(id);
        if (app == null) {
            throw new IllegalStateException("This judge doesn't have the " + id + " app");
        }
        return app;
    }

    private static Plant plant(SampleApp<?> app, String id) {
        return app.catalogue().plant(id).orElseThrow(() -> new IllegalStateException("Unknown plant " + id));
    }

    private void log(String message) {
        out.println(Instant.now() + " " + message);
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
