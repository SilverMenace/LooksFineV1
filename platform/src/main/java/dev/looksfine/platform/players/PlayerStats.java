package dev.looksfine.platform.players;

import dev.looksfine.habits.Habit;
import dev.looksfine.platform.Content;
import dev.looksfine.platform.auth.Player;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The profile and the leaderboard. Both come only from judged results (rounds, verdicts and scores); the
 * interview's feedback is never read here.
 */
@Service
public class PlayerStats {

    private final JdbcClient jdbc;
    private final Content content;

    public PlayerStats(JdbcClient jdbc, Content content) {
        this.jdbc = jdbc;
        this.content = content;
    }

    // ------------------------------------------------------------------ profile

    /**
     * How a player did on one habit. The strength comes from their latest round on it, since the point of a
     * later round is to see whether the idea stuck: "solid" is fixed in the right place with at most one hint,
     * "shaky" is fixed but with more help or the wrong place marked, "weak" is revealed.
     */
    public record HabitStats(String app, int number, String title, String feature, String rule, int rounds, int fixed,
            int revealed, double averageHints, String strength) {
    }

    public record Totals(int points, int finished, int fixed, int revealed, int cleanSpotted, int wrongClaims,
            int hints) {
    }

    public record Profile(String name, Instant joined, Totals totals, Integer rank, List<HabitStats> habits,
            List<HabitStats> weakAreas, int notTried) {
    }

    private record Finished(String app, String habitId, String outcome, int hints, Boolean rightPlace) {
    }

    public Profile profile(Player player) {
        Instant joined = jdbc.sql("select created_at from players where id = ?").param(player.id())
                .query((rs, n) -> rs.getTimestamp(1).toInstant()).single();
        Totals totals = jdbc.sql("""
                        select coalesce((select sum(points) from scores where player_id = :p), 0),
                               count(*) filter (where status = 'FINISHED'),
                               count(*) filter (where outcome = 'FIXED'),
                               count(*) filter (where outcome = 'REVEALED'),
                               count(*) filter (where outcome = 'CLEAN_CORRECT'),
                               coalesce(sum(wrong_nothing), 0),
                               coalesce(sum(hints_used) filter (where status = 'FINISHED'), 0)
                        from rounds where player_id = :p""")
                .param("p", player.id())
                .query((rs, n) -> new Totals(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getInt(5),
                        rs.getInt(6), rs.getInt(7)))
                .single();
        List<Finished> rounds = jdbc.sql("""
                        select r.app, r.habit_id, r.outcome, r.hints_used,
                               (select s.place_correct from submissions s
                                where s.round_id = r.id and not s.nothing_wrong order by s.id limit 1)
                        from rounds r
                        where r.player_id = ? and r.status = 'FINISHED' and r.habit_id is not null
                        order by r.finished_at, r.id""")
                .param(player.id())
                .query((rs, n) -> new Finished(rs.getString(1), rs.getString(2), rs.getString(3), rs.getInt(4), (Boolean) rs.getObject(5)))
                .list();

        Map<String, List<Finished>> byHabit = new LinkedHashMap<>();
        for (Finished round : rounds) {
            byHabit.computeIfAbsent(round.app() + "/" + round.habitId(), id -> new ArrayList<>()).add(round);
        }
        List<HabitStats> habits = new ArrayList<>();
        int notTried = 0;
        for (Content.App app : content.apps()) {
            for (Habit habit : app.playable()) {
                List<Finished> played = byHabit.get(app.id() + "/" + habit.id());
                if (played == null) {
                    notTried++;
                    continue;
                }
                int fixed = (int) played.stream().filter(r -> "FIXED".equals(r.outcome())).count();
                int revealed = (int) played.stream().filter(r -> "REVEALED".equals(r.outcome())).count();
                double hints = played.stream().mapToInt(Finished::hints).average().orElse(0);
                habits.add(new HabitStats(app.id(), habit.number(), habit.title(), habit.feature(), habit.rule(),
                        played.size(), fixed, revealed, Math.round(hints * 10) / 10.0, strength(played.getLast())));
            }
        }
        List<HabitStats> weak = habits.stream()
                .filter(h -> !h.strength().equals("solid"))
                .sorted(Comparator.comparing((HabitStats h) -> h.strength().equals("weak") ? 0 : 1)
                        .thenComparing(HabitStats::averageHints, Comparator.reverseOrder()))
                .toList();
        return new Profile(player.name(), joined, totals, rank(player), habits, weak, notTried);
    }

    static String strength(Finished latest) {
        if (!"FIXED".equals(latest.outcome())) {
            return "weak";
        }
        boolean rightPlace = Boolean.TRUE.equals(latest.rightPlace());
        return rightPlace && latest.hints() <= 1 ? "solid" : "shaky";
    }

    // ------------------------------------------------------------------ leaderboard

    public record Entry(int rank, String name, int points, int rounds, int fixed, int huntsFixed, int cleanSpotted,
            boolean you) {
    }

    private static final String STANDINGS = """
            select p.id, p.name, sum(s.points) as points, count(*) as rounds,
                   count(*) filter (where r.outcome = 'FIXED') as fixed,
                   count(*) filter (where r.outcome = 'FIXED' and r.mode = 'HUNT') as hunts_fixed,
                   count(*) filter (where r.outcome = 'CLEAN_CORRECT') as clean_spotted,
                   rank() over (order by sum(s.points) desc) as rank
            from scores s join players p on p.id = s.player_id join rounds r on r.id = s.round_id
            group by p.id, p.name
            """;

    public List<Entry> leaderboard(Player player, int limit) {
        return jdbc.sql(STANDINGS + " order by points desc, rounds, lower(p.name) limit ?")
                .param(limit)
                .query((rs, n) -> new Entry(rs.getInt("rank"), rs.getString("name"), rs.getInt("points"),
                        rs.getInt("rounds"), rs.getInt("fixed"), rs.getInt("hunts_fixed"), rs.getInt("clean_spotted"),
                        rs.getLong("id") == player.id()))
                .list();
    }

    private Integer rank(Player player) {
        return jdbc.sql("select rank from (" + STANDINGS + ") standings where id = ?").param(player.id())
                .query(Integer.class).optional().orElse(null);
    }
}
