package dev.looksfine.platform.rounds;

import dev.looksfine.habits.Habit;
import dev.looksfine.habits.Hints;
import dev.looksfine.habits.Plant;
import dev.looksfine.habits.Scoring;
import dev.looksfine.habits.kit.Exchange;
import dev.looksfine.habits.source.Placement;
import dev.looksfine.habits.source.SourceTree;
import dev.looksfine.platform.Content;
import dev.looksfine.platform.PlatformProperties;
import dev.looksfine.platform.auth.Player;
import dev.looksfine.platform.web.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Rounds from the player's side: start one, read it, take hints, send an answer, see the result.
 * Checking a fix is never done here: a submission becomes a row in the jobs table, and the judge,
 * which is the only part with Docker access, picks it up.
 */
@Service
public class RoundService {

    static final TypeReference<List<Exchange>> EXCHANGES = new TypeReference<>() {
    };
    static final TypeReference<Map<String, String>> FILES = new TypeReference<>() {
    };
    static final TypeReference<List<String>> STRINGS = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final Content content;
    private final PlatformProperties properties;
    private final JsonMapper json;
    private final SecureRandom random = new SecureRandom();

    public RoundService(JdbcClient jdbc, Content content, PlatformProperties properties, JsonMapper json) {
        this.jdbc = jdbc;
        this.content = content;
        this.properties = properties;
        this.json = json;
    }

    // ------------------------------------------------------------------ rows

    record RoundRow(long id, long playerId, String app, String mode, String habitId, String plantId, String status, String story,
            String plantedEvidence, int hintsUsed, int wrongNothing, String outcome, Instant startedAt,
            Instant finishedAt) {

        boolean hunt() {
            return mode.equals("HUNT");
        }

        boolean clean() {
            return plantId == null;
        }
    }

    private static RoundRow round(ResultSet rs, int row) throws SQLException {
        return new RoundRow(rs.getLong("id"), rs.getLong("player_id"), rs.getString("app"), rs.getString("mode"), rs.getString("habit_id"),
                rs.getString("plant_id"), rs.getString("status"), rs.getString("story"),
                rs.getString("planted_evidence"), rs.getInt("hints_used"), rs.getInt("wrong_nothing"),
                rs.getString("outcome"), instant(rs, "started_at"), instant(rs, "finished_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    RoundRow owned(Player player, long roundId) {
        return jdbc.sql("select * from rounds where id = ? and player_id = ?").params(roundId, player.id())
                .query(RoundService::round).optional()
                .orElseThrow(() -> ApiException.notFound("Round"));
    }

    // ------------------------------------------------------------------ challenges and starting

    public record GuidedChallenge(int number, String feature, String level, boolean solved) {
    }

    public record AppChoice(String id, String description) {
    }

    public record Challenges(String app, List<AppChoice> apps, List<GuidedChallenge> guided, boolean huntUnlocked,
            int guidedFinished, int huntUnlocksAfter) {
    }

    /**
     * The guided challenges of one app. Hunt mode opens after a number of finished guided rounds on any app:
     * the skill carries over.
     */
    public Challenges challenges(Player player, String appId) {
        Content.App app = content.app(appId);
        List<String> solved = jdbc.sql("""
                select distinct habit_id from rounds
                where player_id = ? and app = ? and outcome = 'FIXED' and habit_id is not null""")
                .params(player.id(), app.id()).query(String.class).list();
        List<GuidedChallenge> guided = app.playable().stream()
                .map(habit -> new GuidedChallenge(habit.number(), habit.feature(), habit.level(), solved.contains(habit.id())))
                .toList();
        int finished = guidedFinished(player);
        List<AppChoice> apps = content.apps().stream().map(a -> new AppChoice(a.id(), a.description())).toList();
        return new Challenges(app.id(), apps, guided, finished >= properties.huntUnlocksAfter(), finished,
                properties.huntUnlocksAfter());
    }

    private int guidedFinished(Player player) {
        return jdbc.sql("select count(*) from rounds where player_id = ? and mode = 'GUIDED' and status = 'FINISHED'")
                .param(player.id()).query(Integer.class).single();
    }

    @Transactional
    public long start(Player player, String appId, String mode, Integer challenge) {
        Content.App app = content.app(appId);
        Habit habit;
        Plant plant;
        if ("GUIDED".equals(mode)) {
            if (challenge == null) {
                throw ApiException.badRequest("Pick a challenge");
            }
            habit = app.catalogue().habitNumber(challenge).orElseThrow(() -> ApiException.notFound("Challenge"));
            plant = randomPlant(app, habit);
        } else if ("HUNT".equals(mode)) {
            if (guidedFinished(player) < properties.huntUnlocksAfter()) {
                throw ApiException.unprocessable("Hunt mode opens after " + properties.huntUnlocksAfter() + " guided rounds");
            }
            if (random.nextDouble() < properties.cleanRoundChance()) {
                habit = null;
                plant = null;
            } else {
                List<Habit> habits = app.playable();
                habit = habits.get(random.nextInt(habits.size()));
                plant = randomPlant(app, habit);
            }
        } else {
            throw ApiException.badRequest("Mode must be GUIDED or HUNT");
        }
        long roundId = jdbc.sql("insert into rounds (player_id, app, mode, habit_id, plant_id) values (?, ?, ?, ?, ?) returning id")
                .params(player.id(), app.id(), mode, habit == null ? null : habit.id(), plant == null ? null : plant.id())
                .query(Long.class).single();
        jdbc.sql("insert into jobs (kind, round_id, stage) values ('SETUP', ?, 'Waiting for the judge')")
                .param(roundId).update();
        return roundId;
    }

    private Plant randomPlant(Content.App app, Habit habit) {
        List<Plant> plants = app.catalogue().plantsOf(habit.id());
        return plants.get(random.nextInt(plants.size()));
    }

    // ------------------------------------------------------------------ reading a round

    public record CodeFile(String path, String content, boolean editable) {
    }

    public record AttemptView(long id, boolean nothingWrong, String status, String stage, Boolean passed, String headline) {
    }

    public record RoundView(long id, String app, String mode, String status, String setupStage, String story, String feature,
            String level, Integer challenge, Instant startedAt, Instant finishedAt, List<String> hints,
            List<CodeFile> files, List<AttemptView> attempts, String outcome) {
    }

    public RoundView view(Player player, long roundId) {
        RoundRow round = owned(player, roundId);
        boolean ready = round.status().equals("READY") || round.status().equals("FINISHED");
        boolean guided = !round.hunt();
        Content.App app = content.app(round.app());
        Habit habit = round.habitId() == null ? null : app.habit(round.habitId());
        String setupStage = jdbc.sql("select coalesce(stage, status) from jobs where round_id = ? and kind = 'SETUP'")
                .param(roundId).query(String.class).optional().orElse(null);

        List<String> hints = new ArrayList<>();
        for (int i = 0; i < round.hintsUsed(); i++) {
            hints.add(hintText(round, i));
        }
        List<CodeFile> files = new ArrayList<>();
        if (ready) {
            SourceTree given = app.given(round.plantId());
            for (String path : given.paths()) {
                files.add(new CodeFile(path, given.file(path), true));
            }
            app.testFiles().forEach((path, text) -> files.add(new CodeFile(path, text, false)));
        }
        boolean finished = round.status().equals("FINISHED");
        return new RoundView(round.id(), round.app(), round.mode(), round.status(), round.status().equals("SETTING_UP") ? setupStage : null,
                guided && ready ? round.story() : null,
                guided || finished ? (habit == null ? null : habit.feature()) : null,
                guided || finished ? (habit == null ? null : habit.level()) : null,
                guided || finished ? (habit == null ? null : habit.number()) : null,
                round.startedAt(), round.finishedAt(), hints, files, attempts(roundId), round.outcome());
    }

    List<AttemptView> attempts(long roundId) {
        return jdbc.sql("""
                        select s.id, s.nothing_wrong, j.status, j.stage, v.passed, v.headline
                        from submissions s
                        left join jobs j on j.submission_id = s.id
                        left join verdicts v on v.submission_id = s.id
                        where s.round_id = ? order by s.id""")
                .param(roundId)
                .query((rs, n) -> new AttemptView(rs.getLong(1), rs.getBoolean(2),
                        rs.getString(3) == null ? "DONE" : rs.getString(3), rs.getString(4),
                        (Boolean) rs.getObject(5), rs.getString(6)))
                .list();
    }

    public record RoundSummary(long id, String app, String mode, String status, String outcome, Integer challenge, String feature,
            Integer points, Instant createdAt) {
    }

    public List<RoundSummary> mine(Player player) {
        return jdbc.sql("""
                        select r.id, r.app, r.mode, r.status, r.outcome, r.habit_id, r.created_at, s.points
                        from rounds r left join scores s on s.round_id = r.id
                        where r.player_id = ? order by r.id desc limit 50""")
                .param(player.id())
                .query((rs, n) -> {
                    String habitId = rs.getString("habit_id");
                    boolean show = habitId != null && (rs.getString("mode").equals("GUIDED") || "FINISHED".equals(rs.getString("status")));
                    Habit habit = show ? content.app(rs.getString("app")).habit(habitId) : null;
                    return new RoundSummary(rs.getLong("id"), rs.getString("app"), rs.getString("mode"), rs.getString("status"),
                            rs.getString("outcome"), habit == null ? null : habit.number(),
                            habit == null ? null : habit.feature(), (Integer) rs.getObject("points"),
                            rs.getTimestamp("created_at").toInstant());
                })
                .list();
    }

    // ------------------------------------------------------------------ hints

    public record HintView(int number, String text) {
    }

    @Transactional
    public HintView hint(Player player, long roundId) {
        RoundRow round = owned(player, roundId);
        requirePlayable(round);
        if (round.hintsUsed() >= Hints.COUNT) {
            throw ApiException.unprocessable("That was the last hint");
        }
        int updated = jdbc.sql("update rounds set hints_used = hints_used + 1 where id = ? and hints_used = ?")
                .params(roundId, round.hintsUsed()).update();
        if (updated == 0) {
            throw ApiException.conflict("Hint already taken, refresh");
        }
        return new HintView(round.hintsUsed() + 1, hintText(round, round.hintsUsed()));
    }

    private String hintText(RoundRow round, int index) {
        if (round.clean()) {
            return Hints.hint(null, null, index);
        }
        Content.App app = content.app(round.app());
        return Hints.hint(app.habit(round.habitId()), app.plant(round.plantId()), index);
    }

    // ------------------------------------------------------------------ answering

    public record Answer(boolean nothingWrong, Map<String, String> files, String markedFile, Integer markedLine,
            String explanation) {
    }

    public record AnswerResult(long submissionId, boolean queued, Boolean passed, String headline) {
    }

    @Transactional
    public AnswerResult answer(Player player, long roundId, Answer answer) {
        RoundRow round = jdbc.sql("select * from rounds where id = ? and player_id = ? for update")
                .params(roundId, player.id()).query(RoundService::round).optional()
                .orElseThrow(() -> ApiException.notFound("Round"));
        requirePlayable(round);
        boolean checking = jdbc.sql("select count(*) > 0 from jobs where round_id = ? and kind = 'CHECK' and status in ('QUEUED', 'RUNNING')")
                .param(roundId).query(Boolean.class).single();
        if (checking) {
            throw ApiException.conflict("Your last answer is still being checked");
        }
        return answer.nothingWrong() ? nothingWrong(round) : fix(round, answer);
    }

    private AnswerResult nothingWrong(RoundRow round) {
        if (!round.hunt()) {
            throw ApiException.unprocessable("Guided rounds always have a hole: the brief shows what an attacker did");
        }
        long submissionId = jdbc.sql("insert into submissions (round_id, nothing_wrong) values (?, true) returning id")
                .param(round.id()).query(Long.class).single();
        Scoring scoring = content.scoring();
        if (round.clean()) {
            String headline = "Right: there was nothing wrong in this round.";
            saveVerdict(submissionId, true, headline, List.of("About one hunt round in five is clean. Saying so when "
                    + "it's true means you checked instead of guessing."));
            finish(round.id(), "CLEAN_CORRECT");
            saveScore(round, scoring.cleanCorrect(round.hintsUsed()));
            return new AnswerResult(submissionId, false, true, headline);
        }
        String headline = "Not this time: there is a hole in this round. Keep looking.";
        saveVerdict(submissionId, false, headline, List.of());
        jdbc.sql("update rounds set wrong_nothing = wrong_nothing + 1 where id = ?").param(round.id()).update();
        return new AnswerResult(submissionId, false, false, headline);
    }

    private AnswerResult fix(RoundRow round, Answer answer) {
        if (answer.markedFile() == null || answer.markedLine() == null) {
            throw ApiException.unprocessable("Mark the risky code first: put the cursor on it and press \"Mark\"");
        }
        if (answer.explanation() == null || answer.explanation().strip().length() < 10) {
            throw ApiException.unprocessable("Say in a sentence what an attacker could do");
        }
        Content.App app = content.app(round.app());
        SourceTree given = app.given(round.plantId());
        Map<String, String> changed = new LinkedHashMap<>();
        if (answer.files() != null) {
            answer.files().forEach((path, text) -> {
                if (text == null) {
                    throw ApiException.unprocessable("A file was sent without its content: " + path);
                }
                if (!text.equals(given.file(path))) {
                    changed.put(path, text);
                }
            });
        }
        SourceTree.Submission submission = given.withEdits(changed);
        if (!submission.valid()) {
            throw ApiException.unprocessable(String.join("; ", submission.problems()));
        }
        if (changed.isEmpty()) {
            throw ApiException.unprocessable("You haven't changed any code yet. Fix the problem, then check again");
        }
        if (!given.has(answer.markedFile())) {
            throw ApiException.unprocessable("The marked file isn't part of the app's code");
        }
        boolean placeCorrect = !round.clean()
                && Placement.isRightPlace(app.original(), app.plant(round.plantId()), answer.markedFile(), answer.markedLine());
        long submissionId = jdbc.sql("""
                        insert into submissions (round_id, nothing_wrong, files, marked_file, marked_line, explanation, place_correct)
                        values (?, false, ?, ?, ?, ?, ?) returning id""")
                .params(round.id(), json.writeValueAsString(changed), answer.markedFile(), answer.markedLine(),
                        answer.explanation().strip(), placeCorrect)
                .query(Long.class).single();
        jdbc.sql("insert into jobs (kind, round_id, submission_id, stage) values ('CHECK', ?, ?, 'Waiting for the judge')")
                .params(round.id(), submissionId).update();
        return new AnswerResult(submissionId, true, null, null);
    }

    @Transactional
    public void reveal(Player player, long roundId) {
        RoundRow round = owned(player, roundId);
        if (round.status().equals("FINISHED")) {
            return;
        }
        requirePlayable(round);
        boolean checking = jdbc.sql("select count(*) > 0 from jobs where round_id = ? and kind = 'CHECK' and status in ('QUEUED', 'RUNNING')")
                .param(roundId).query(Boolean.class).single();
        if (checking) {
            throw ApiException.conflict("Wait for the current check to finish");
        }
        finish(roundId, "REVEALED");
        saveScore(round, content.scoring().revealed(round.wrongNothing()));
    }

    private void requirePlayable(RoundRow round) {
        if (round.status().equals("SETTING_UP")) {
            throw ApiException.conflict("The round is still being set up");
        }
        if (!round.status().equals("READY")) {
            throw ApiException.conflict("This round is " + round.status().toLowerCase());
        }
    }

    private void saveVerdict(long submissionId, boolean passed, String headline, List<String> details) {
        jdbc.sql("""
                        insert into verdicts (submission_id, passed, headline, details, evidence)
                        values (?, ?, ?, ?, '[]') on conflict (submission_id) do nothing""")
                .params(submissionId, passed, headline, json.writeValueAsString(details)).update();
    }

    private void finish(long roundId, String outcome) {
        jdbc.sql("update rounds set status = 'FINISHED', outcome = ?, finished_at = now() where id = ? and status = 'READY'")
                .params(outcome, roundId).update();
    }

    private void saveScore(RoundRow round, Scoring.Score score) {
        jdbc.sql("""
                        insert into scores (round_id, player_id, points, breakdown) values (?, ?, ?, ?)
                        on conflict (round_id) do nothing""")
                .params(round.id(), round.playerId(), score.points(), json.writeValueAsString(score.breakdown()))
                .update();
    }

    // ------------------------------------------------------------------ submissions and results

    public record SubmissionView(long id, long roundId, String status, String stage, Boolean passed, String headline,
            List<String> details, boolean roundFinished) {
    }

    public SubmissionView submission(Player player, long submissionId) {
        Optional<SubmissionView> view = jdbc.sql("""
                        select s.id, s.round_id, j.status, j.stage, v.passed, v.headline, v.details, r.status as round_status
                        from submissions s
                        join rounds r on r.id = s.round_id
                        left join jobs j on j.submission_id = s.id
                        left join verdicts v on v.submission_id = s.id
                        where s.id = ? and r.player_id = ?""")
                .params(submissionId, player.id())
                .query((rs, n) -> new SubmissionView(rs.getLong("id"), rs.getLong("round_id"),
                        rs.getString("status") == null ? "DONE" : rs.getString("status"), rs.getString("stage"),
                        (Boolean) rs.getObject("passed"), rs.getString("headline"),
                        rs.getString("details") == null ? List.of() : json.readValue(rs.getString("details"), STRINGS),
                        "FINISHED".equals(rs.getString("round_status"))))
                .optional();
        return view.orElseThrow(() -> ApiException.notFound("Submission"));
    }

    public record FileChange(String path, String original, String given) {
    }

    public record HabitView(int number, String title, String level, String feature, String description,
            String explanation, String rule) {
    }

    public record Replay(String story, List<Exchange> before, String afterHeadline, List<Exchange> after) {
    }

    public record Mark(String file, Integer line, boolean correct, String explanation) {
    }

    public record ResultView(long roundId, String app, String mode, String outcome, boolean clean, HabitView habit,
            List<FileChange> changes, Replay replay, Mark mark, Integer points, Map<String, Integer> breakdown,
            long seconds, int hintsUsed) {
    }

    public ResultView result(Player player, long roundId) {
        RoundRow round = owned(player, roundId);
        if (!round.status().equals("FINISHED")) {
            throw new ApiException(HttpStatus.CONFLICT, "Finish the round (or reveal it) to see the answer");
        }
        HabitView habitView = null;
        List<FileChange> changes = new ArrayList<>();
        if (!round.clean()) {
            Content.App app = content.app(round.app());
            Habit habit = app.habit(round.habitId());
            habitView = new HabitView(habit.number(), habit.title(), habit.level(), habit.feature(), habit.description(),
                    habit.explanation(), habit.rule());
            Plant plant = app.plant(round.plantId());
            SourceTree given = app.given(plant.id());
            for (String path : plant.files()) {
                changes.add(new FileChange(path, app.original().file(path), given.file(path)));
            }
        }
        List<Exchange> before = round.plantedEvidence() == null ? List.of() : json.readValue(round.plantedEvidence(), EXCHANGES);
        record After(String headline, String evidence) {
        }
        Optional<After> after = jdbc.sql("""
                        select v.headline, v.evidence from verdicts v join submissions s on s.id = v.submission_id
                        where s.round_id = ? and not s.nothing_wrong order by v.passed desc, s.id desc limit 1""")
                .param(roundId).query((rs, n) -> new After(rs.getString(1), rs.getString(2))).optional();
        Replay replay = new Replay(round.story(), before, after.map(After::headline).orElse(null),
                after.map(a -> json.readValue(a.evidence(), EXCHANGES)).orElse(List.of()));
        Mark mark = jdbc.sql("""
                        select marked_file, marked_line, place_correct, explanation from submissions
                        where round_id = ? and not nothing_wrong order by id limit 1""")
                .param(roundId)
                .query((rs, n) -> new Mark(rs.getString(1), (Integer) rs.getObject(2), rs.getBoolean(3), rs.getString(4)))
                .optional().orElse(null);
        record ScoreRow(int points, String breakdown) {
        }
        Optional<ScoreRow> score = jdbc.sql("select points, breakdown from scores where round_id = ?").param(roundId)
                .query((rs, n) -> new ScoreRow(rs.getInt(1), rs.getString(2))).optional();
        long seconds = round.startedAt() == null || round.finishedAt() == null ? 0
                : java.time.Duration.between(round.startedAt(), round.finishedAt()).toSeconds();
        return new ResultView(roundId, round.app(), round.mode(), round.outcome(), round.clean(), habitView, changes, replay, mark,
                score.map(ScoreRow::points).orElse(null),
                score.map(s -> json.readValue(s.breakdown(), new TypeReference<LinkedHashMap<String, Integer>>() {
                })).map(m -> (Map<String, Integer>) m).orElse(Map.of()),
                seconds, round.hintsUsed());
    }
}
