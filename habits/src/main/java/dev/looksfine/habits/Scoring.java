package dev.looksfine.habits;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

/**
 * Points for a finished round, from the rules in scoring.properties. Inputs are judged facts only:
 * mode, level, whether the fix passed, whether the place was right on the first try, hints and time.
 */
public final class Scoring {

    /** Points plus the lines that explain them, e.g. "Passing fix (medium): 150". */
    public record Score(int points, Map<String, Integer> breakdown) {
    }

    private final Properties rules = new Properties();

    public Scoring() {
        try (InputStream in = Scoring.class.getClassLoader().getResourceAsStream("scoring.properties")) {
            if (in == null) {
                throw new IllegalStateException("Missing scoring.properties");
            }
            rules.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A round with a hole, finished with a passing fix. */
    public Score fixed(String level, boolean hunt, boolean placeRightFirstTry, int hintsUsed, Duration time,
            int wrongNothingClaims) {
        Map<String, Integer> lines = new LinkedHashMap<>();
        int base = number("base." + level);
        lines.put("Passing fix (" + level + ")", base);
        if (hunt) {
            lines.put("Hunt mode", (int) Math.round(base * decimal("hunt.multiplier")) - base);
        }
        if (placeRightFirstTry) {
            lines.put("Right place on the first try", number("place.bonus"));
        }
        for (int hint = 1; hint <= Math.min(hintsUsed, 3); hint++) {
            lines.put("Hint " + hint, -number("hint." + hint + ".cost"));
        }
        int timeBonus = timeBonus(time);
        if (timeBonus > 0) {
            lines.put("Time (" + time.toMinutes() + " min)", timeBonus);
        }
        if (wrongNothingClaims > 0) {
            lines.put("Said \"nothing wrong\" " + wrongNothingClaims + "x", wrongNothingClaims * missedHolePenalty());
        }
        return total(lines);
    }

    /** A clean hunt round answered "nothing wrong". */
    public Score cleanCorrect(int hintsUsed) {
        Map<String, Integer> lines = new LinkedHashMap<>();
        lines.put("Rightly said nothing was wrong", number("clean.correct"));
        for (int hint = 1; hint <= Math.min(hintsUsed, 3); hint++) {
            lines.put("Hint " + hint, -number("hint." + hint + ".cost"));
        }
        return total(lines);
    }

    /** Claimed a hole in a clean round. */
    public Score cleanFalseClaim() {
        return total(new LinkedHashMap<>(Map.of("Claimed a hole that wasn't there", number("clean.false.claim"))));
    }

    /** Points lost for saying "nothing wrong" when there was a hole. Applied to the round when it ends. */
    public int missedHolePenalty() {
        return number("missed.hole");
    }

    /** A round that was revealed instead of solved scores nothing (but nothing negative either). */
    public Score revealed(int wrongNothingClaims) {
        Map<String, Integer> lines = new LinkedHashMap<>();
        lines.put("Answer revealed", 0);
        if (wrongNothingClaims > 0) {
            lines.put("Said \"nothing wrong\" " + wrongNothingClaims + "x", wrongNothingClaims * missedHolePenalty());
        }
        return total(lines);
    }

    int timeBonus(Duration time) {
        double minutes = time.toSeconds() / 60.0;
        double full = number("time.full.minutes");
        double zero = number("time.zero.minutes");
        if (minutes <= full) {
            return number("time.bonus");
        }
        if (minutes >= zero) {
            return 0;
        }
        return (int) Math.round(number("time.bonus") * (zero - minutes) / (zero - full));
    }

    private Score total(Map<String, Integer> lines) {
        return new Score(lines.values().stream().mapToInt(Integer::intValue).sum(), lines);
    }

    private int number(String key) {
        String value = rules.getProperty(key);
        if (value == null) {
            throw new IllegalStateException("scoring.properties has no " + key);
        }
        return Integer.parseInt(value.strip());
    }

    private double decimal(String key) {
        return Double.parseDouble(rules.getProperty(key).strip());
    }
}
