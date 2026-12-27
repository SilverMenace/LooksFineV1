package dev.looksfine.platform.interview;

import dev.looksfine.habits.Habit;
import dev.looksfine.habits.Plant;
import dev.looksfine.platform.Content;
import dev.looksfine.platform.auth.Player;
import dev.looksfine.platform.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The follow-up interview after a planted round. The code search picks the planted method and the code around
 * it; the model writes three main questions about those excerpts, asked one at a time. After each answer it gives
 * feedback, and when an answer is only partly right it may ask one follow-up about what was missing.
 *
 * The interview never touches the scores table, so nothing a player writes can change their points. Their answers
 * also reach the model only as fenced data, with a random marker they can't guess. A follow-up is only allowed
 * after a "partly" rating, so an answer that tries to steer the model doesn't get to shape the next question
 * (checked by {@code scripts/interview-test.sh}).
 */
@Service
public class InterviewService {

    private static final Logger log = LoggerFactory.getLogger(InterviewService.class);

    static final int QUESTIONS = 3;
    static final int RELATED = 3;
    static final int MAX_ANSWER = 1500;
    static final int MIN_ANSWER = 10;
    private static final int STALE_MINUTES = 5;
    private static final List<String> VERDICTS = List.of("solid", "partly", "missed");
    private static final TypeReference<List<Turn>> TURNS = new TypeReference<>() {
    };

    /**
     * One question and, once answered, the answer and the feedback. "main" questions come from the first call;
     * a "followup" belongs to the main question before it and is about the same code.
     */
    public record Turn(String kind, String question, String file, String method, int startLine, int endLine,
            String code, String answer, String verdict, String comment, Double seconds) {

        Turn answered(String text) {
            return new Turn(kind, question, file, method, startLine, endLine, code, text, null, null, null);
        }

        Turn marked(String verdict, String comment, double seconds) {
            return new Turn(kind, question, file, method, startLine, endLine, code, answer, verdict, comment, seconds);
        }

        Turn followUp(String text) {
            return new Turn("followup", text, file, method, startLine, endLine, code, null, null, null, null);
        }
    }

    public record View(String status, boolean available, String model, List<Turn> turns, String error,
            Double askSeconds) {
    }

    private final JdbcClient jdbc;
    private final Content content;
    private final LocalModel model;
    private final JsonMapper json;
    private final SecureRandom random = new SecureRandom();
    // One model call at a time: the local model has one slot, and a 16 GB laptop can't hold two copies.
    private final ExecutorService worker = Executors.newSingleThreadExecutor(Thread.ofVirtual().factory());

    public InterviewService(JdbcClient jdbc, Content content, LocalModel model, JsonMapper json) {
        this.jdbc = jdbc;
        this.content = content;
        this.model = model;
        this.json = json;
    }

    // ------------------------------------------------------------------ rows

    private record RoundInfo(String status, String app, String habitId, String plantId) {
    }

    private record Row(String status, String model, String turns, String error, Integer askMillis) {
    }

    private RoundInfo round(Player player, long roundId) {
        return jdbc.sql("select status, app, habit_id, plant_id from rounds where id = ? and player_id = ?")
                .params(roundId, player.id())
                .query((rs, n) -> new RoundInfo(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)))
                .optional().orElseThrow(() -> ApiException.notFound("Round"));
    }

    private Optional<Row> row(long roundId) {
        return jdbc.sql("select status, model, turns, error, ask_millis from interviews where round_id = ?")
                .param(roundId)
                .query((rs, n) -> new Row(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        (Integer) rs.getObject(5)))
                .optional();
    }

    private List<Turn> turns(long roundId) {
        return row(roundId).map(Row::turns).map(text -> json.readValue(text, TURNS)).orElseThrow();
    }

    private void saveTurns(long roundId, List<Turn> turns, String status) {
        jdbc.sql("update interviews set turns = ?, status = ?, error = null, updated_at = now() where round_id = ?")
                .params(json.writeValueAsString(turns), status, roundId).update();
    }

    // ------------------------------------------------------------------ player actions

    public View view(Player player, long roundId) {
        round(player, roundId);
        recoverStale(roundId);
        return row(roundId)
                .map(row -> new View(row.status(), true, row.model(),
                        row.turns() == null ? List.of() : json.readValue(row.turns(), TURNS), row.error(),
                        row.askMillis() == null ? null : row.askMillis() / 1000.0))
                .orElseGet(() -> new View("NONE", model.reachable(), model.name(), List.of(), null, null));
    }

    /** Starts the interview, or restarts it after a failure. Asking runs in the background; poll the view. */
    public View start(Player player, long roundId) {
        RoundInfo round = round(player, roundId);
        if (!round.status().equals("FINISHED")) {
            throw ApiException.conflict("Finish the round first");
        }
        if (round.plantId() == null) {
            throw ApiException.unprocessable("Clean rounds have no interview: there was no hole to ask about");
        }
        if (!model.enabled()) {
            throw ApiException.unprocessable("The interview is switched off on this server");
        }
        int claimed = jdbc.sql("""
                        insert into interviews (round_id, status, model) values (?, 'ASKING', ?)
                        on conflict (round_id) do update set status = 'ASKING', error = null, updated_at = now()
                        where interviews.status = 'FAILED'
                           or (interviews.status = 'ASKING' and interviews.updated_at < now() - make_interval(mins => ?))""")
                .params(roundId, model.name(), STALE_MINUTES).update();
        if (claimed > 0) {
            Content.App app = content.app(round.app());
            Habit habit = app.habit(round.habitId());
            Plant plant = app.plant(round.plantId());
            worker.submit(() -> ask(roundId, app, habit, plant));
        }
        return view(player, roundId);
    }

    /** Answers the current question. The feedback (and maybe a follow-up) is worked out in the background. */
    public View answer(Player player, long roundId, String answer) {
        RoundInfo round = round(player, roundId);
        String text = answer == null ? "" : answer.strip();
        if (text.length() > MAX_ANSWER) {
            throw ApiException.unprocessable("Keep the answer under " + MAX_ANSWER + " characters");
        }
        // Claiming the row first means two answers sent at once can't both be taken for the same question.
        int claimed = jdbc.sql("""
                        update interviews set status = 'MARKING', error = null, updated_at = now()
                        where round_id = ? and status = 'READY'""")
                .param(roundId).update();
        if (claimed == 0) {
            throw ApiException.conflict("No question is waiting for an answer");
        }
        List<Turn> turns = new ArrayList<>(turns(roundId));
        int current = current(turns);
        turns.set(current, turns.get(current).answered(text));
        saveTurns(roundId, turns, "MARKING");
        Content.App app = content.app(round.app());
        Habit habit = app.habit(round.habitId());
        Plant plant = app.plant(round.plantId());
        log.info("Round {}: answer to turn {} queued", roundId, current);
        worker.submit(() -> mark(roundId, app.description(), habit, plant, current));
        return view(player, roundId);
    }

    /** The first unanswered turn. */
    static int current(List<Turn> turns) {
        for (int i = 0; i < turns.size(); i++) {
            if (turns.get(i).answer() == null) {
                return i;
            }
        }
        throw ApiException.conflict("Every question has been answered");
    }

    // ------------------------------------------------------------------ asking

    private void ask(long roundId, Content.App app, Habit habit, Plant plant) {
        long started = System.nanoTime();
        try {
            List<CodeSearch.Chunk> excerpts = excerpts(app, habit, plant);
            List<Turn> questions = null;
            String problem = null;
            for (int attempt = 0; attempt < 2 && questions == null; attempt++) {
                JsonNode answer = model.ask(Prompts.askSystem(app.description()), Prompts.askUser(habit, excerpts), "questions",
                        Prompts.questionSchema(json, excerpts.size()), 1200);
                try {
                    questions = questions(answer, excerpts);
                } catch (IllegalArgumentException e) {
                    problem = e.getMessage();
                }
            }
            if (questions == null) {
                fail(roundId, "The model's questions didn't make sense (" + problem + "). Try again.");
                return;
            }
            jdbc.sql("""
                            update interviews set status = 'READY', turns = ?, ask_millis = ?, updated_at = now()
                            where round_id = ? and status = 'ASKING'""")
                    .params(json.writeValueAsString(questions), millis(started), roundId).update();
        } catch (LocalModel.Unavailable e) {
            fail(roundId, e.getMessage());
        } catch (RuntimeException e) {
            fail(roundId, "Something went wrong while asking (" + e.getClass().getSimpleName() + ")");
        }
    }

    /** The planted method first, then its callers and the most similar methods in the code the player was given. */
    List<CodeSearch.Chunk> excerpts(Content.App app, Habit habit, Plant plant) {
        CodeSearch search = new CodeSearch(app.given(plant.id()));
        CodeSearch.Chunk planted = search.find(plant.file(), plant.method())
                .orElseThrow(() -> new IllegalStateException("Planted method not found: " + plant.method()));
        List<CodeSearch.Chunk> excerpts = new ArrayList<>(List.of(planted));
        excerpts.addAll(search.related(planted, habit.description() + " " + habit.question(), RELATED));
        return excerpts;
    }

    static List<Turn> questions(JsonNode answer, List<CodeSearch.Chunk> excerpts) {
        JsonNode items = answer.path("questions");
        if (!items.isArray() || items.size() != QUESTIONS) {
            throw new IllegalArgumentException("expected " + QUESTIONS + " questions");
        }
        List<Turn> questions = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JsonNode item : items) {
            String label = item.path("excerpt").asString();
            String text = named(item.path("question").asString().strip(), excerpts);
            int index = Prompts.labelIndex(label);
            if (index < 0 || index >= excerpts.size()) {
                throw new IllegalArgumentException("unknown excerpt " + label);
            }
            if (!question(text) || !seen.add(text.toLowerCase())) {
                throw new IllegalArgumentException("a question was empty, too long or repeated");
            }
            CodeSearch.Chunk chunk = excerpts.get(index);
            questions.add(new Turn("main", text, chunk.file(), chunk.label(), chunk.startLine(), chunk.endLine(),
                    chunk.code(), null, null, null, null));
        }
        return questions;
    }

    /** The player never sees the excerpt labels, so "C2" in a question becomes the excerpt's method name. */
    static String named(String text, List<CodeSearch.Chunk> excerpts) {
        return java.util.regex.Pattern.compile("`?\\b(C[1-9])\\b`?").matcher(text).replaceAll(m -> {
            int index = Prompts.labelIndex(m.group(1));
            return index < excerpts.size() ? "`" + excerpts.get(index).label() + "`" : m.group();
        });
    }

    static boolean question(String text) {
        return text.length() >= 15 && text.length() <= 400 && text.endsWith("?");
    }

    // ------------------------------------------------------------------ feedback

    private void mark(long roundId, String appDescription, Habit habit, Plant plant, int index) {
        long started = System.nanoTime();
        log.info("Round {}: reading the answer to turn {}", roundId, index);
        try {
            List<Turn> turns = new ArrayList<>(turns(roundId));
            Turn turn = turns.get(index);
            Feedback feedback;
            if (turn.answer().length() < MIN_ANSWER) {
                feedback = new Feedback("missed", "No answer to this one.", null);
            } else {
                byte[] bytes = new byte[6];
                random.nextBytes(bytes);
                String nonce = HexFormat.of().formatHex(bytes);
                Turn main = turn.kind().equals("followup") ? turns.get(index - 1) : null;
                JsonNode answer = model.ask(Prompts.markSystem(appDescription), Prompts.markUser(habit, main, turn, planted(turn, plant), nonce),
                        "feedback", Prompts.feedbackSchema(json), 700);
                feedback = feedback(answer, turn);
            }
            turns.set(index, turn.marked(feedback.verdict(), feedback.comment(), millis(started) / 1000.0));
            if (feedback.followUp() != null) {
                turns.add(index + 1, turn.followUp(feedback.followUp()));
            }
            boolean more = turns.stream().anyMatch(t -> t.answer() == null);
            saveTurns(roundId, turns, more ? "READY" : "DONE");
        } catch (LocalModel.Unavailable e) {
            retryable(roundId, index, e.getMessage());
        } catch (RuntimeException e) {
            retryable(roundId, index, "Something went wrong while reading your answer (" + e.getClass().getSimpleName() + ")");
        }
    }

    /** Whether the turn is about the planted method (the excerpt label is "Class.method"). */
    static boolean planted(Turn turn, Plant plant) {
        return turn.file().equals(plant.file()) && turn.method().endsWith("." + plant.method());
    }

    record Feedback(String verdict, String comment, String followUp) {
    }

    /**
     * The model's feedback, checked by code. A verdict outside the list counts as "missed". A follow-up is kept
     * only after a "partly" on a main question, and only if it's a real question: a "solid" needs none, and a
     * "missed" (which is what an attempt to instruct the model gets) shouldn't shape what comes next.
     */
    static Feedback feedback(JsonNode answer, Turn turn) {
        String verdict = answer.path("verdict").asString();
        verdict = VERDICTS.contains(verdict) ? verdict : "missed";
        String comment = answer.path("comment").asString().strip();
        if (comment.length() > 600) {
            comment = comment.substring(0, 600) + "…";
        }
        String followUp = answer.path("followUp").asString().strip();
        boolean keep = verdict.equals("partly") && turn.kind().equals("main") && question(followUp)
                && !followUp.equalsIgnoreCase(turn.question());
        return new Feedback(verdict, comment, keep ? followUp : null);
    }

    // ------------------------------------------------------------------ helpers

    /**
     * If the platform stopped while it was reading an answer, the interview would wait forever. After a few
     * minutes the answer is handed back instead, so the player can send it again.
     */
    private void recoverStale(long roundId) {
        boolean stale = jdbc.sql("""
                        select count(*) > 0 from interviews where round_id = ? and status = 'MARKING'
                          and updated_at < now() - make_interval(mins => ?)""")
                .params(roundId, STALE_MINUTES).query(Boolean.class).single();
        if (!stale) {
            return;
        }
        List<Turn> turns = turns(roundId);
        for (int i = 0; i < turns.size(); i++) {
            if (turns.get(i).answer() != null && turns.get(i).verdict() == null) {
                retryable(roundId, i, "Reading your answer took too long. Send it again.");
                return;
            }
        }
    }

    private void fail(long roundId, String message) {
        jdbc.sql("update interviews set status = 'FAILED', error = ?, updated_at = now() where round_id = ? and status = 'ASKING'")
                .params(message, roundId).update();
    }

    /** Feedback failed: the question goes back to waiting, so the player can send the answer again. */
    private void retryable(long roundId, int index, String message) {
        List<Turn> turns = new ArrayList<>(turns(roundId));
        Turn turn = turns.get(index);
        turns.set(index, new Turn(turn.kind(), turn.question(), turn.file(), turn.method(), turn.startLine(),
                turn.endLine(), turn.code(), null, null, null, null));
        jdbc.sql("update interviews set turns = ?, status = 'READY', error = ?, updated_at = now() where round_id = ?")
                .params(json.writeValueAsString(turns), message, roundId).update();
    }

    private static int millis(long started) {
        return (int) ((System.nanoTime() - started) / 1_000_000);
    }
}
