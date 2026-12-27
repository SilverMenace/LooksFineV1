package dev.looksfine.judge.bench;

import dev.looksfine.habits.Habit;

import java.util.List;
import java.util.Locale;

/**
 * Grades one answer by code. On a planted case, a catch needs a finding in one of the case's places
 * ("Class.method": habit.json's locations plus the plant's own method) with one of the habit's accepted types. On a clean case, any finding is a false alarm.
 */
public final class Grader {

    public enum Outcome {
        /** Planted: right place and right type of problem. */
        CAUGHT,
        /** Planted: right place, but called a different kind of problem. Counts as a miss. */
        PLACE_ONLY,
        /** Planted: nothing reported in the right place. */
        MISSED,
        /** Clean: nothing reported. */
        QUIET,
        /** Clean: something reported. */
        FALSE_ALARM,
        /**
         * The answer couldn't be read. Reported on its own; on a planted case it counts as a miss, and on a
         * clean case it is left out of the false-alarm rate.
         */
        INVALID
    }

    private Grader() {
    }

    public static Outcome grade(Cases.Case benchCase, Finding.Parsed parsed) {
        if (!parsed.valid()) {
            return Outcome.INVALID;
        }
        if (benchCase.clean()) {
            return parsed.findings().isEmpty() ? Outcome.QUIET : Outcome.FALSE_ALARM;
        }
        Outcome best = Outcome.MISSED;
        for (Finding finding : parsed.findings()) {
            if (atLocation(finding, benchCase.places())) {
                if (hasType(finding, benchCase.habit().benchmark())) {
                    return Outcome.CAUGHT;
                }
                best = Outcome.PLACE_ONLY;
            }
        }
        return best;
    }

    static boolean atLocation(Finding finding, java.util.List<String> places) {
        String className = className(finding.file());
        String method = finding.method().strip();
        int paren = method.indexOf('(');
        if (paren >= 0) {
            method = method.substring(0, paren);
        }
        method = method.replace('#', '.').replace("::", ".").strip();
        int dot = method.lastIndexOf('.');
        if (dot >= 0) {
            String prefix = method.substring(0, dot);
            className = prefix.substring(prefix.lastIndexOf('.') + 1);
            method = method.substring(dot + 1);
        }
        for (String location : places) {
            int split = location.indexOf('.');
            if (location.substring(0, split).equalsIgnoreCase(className)
                    && location.substring(split + 1).equalsIgnoreCase(method.strip())) {
                return true;
            }
        }
        return false;
    }

    static boolean hasType(Finding finding, Habit.Benchmark benchmark) {
        return benchmark.types().contains(normalType(finding.type()));
    }

    static String normalType(String type) {
        return type.strip().toLowerCase(Locale.ROOT).replaceAll("[\\s_]+", "-");
    }

    private static String className(String file) {
        String name = file.strip().replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1);
        return name.endsWith(".java") ? name.substring(0, name.length() - 5) : name;
    }

    /** Planted outcomes that count as caught. */
    public static boolean caught(Outcome outcome) {
        return outcome == Outcome.CAUGHT;
    }

    public static List<Outcome> plantedOutcomes() {
        return List.of(Outcome.CAUGHT, Outcome.PLACE_ONLY, Outcome.MISSED, Outcome.INVALID);
    }
}
