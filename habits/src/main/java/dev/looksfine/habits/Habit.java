package dev.looksfine.habits;

import java.util.List;

/**
 * One lazy habit, as described in the catalogue. Hint 1 names the feature; hints 2 and 3 come from
 * the plant (which file, which method) plus the question to ask about that method.
 */
public record Habit(
        String id,
        int number,
        String title,
        String level,
        String feature,
        String description,
        String featureHint,
        String question,
        String rule,
        String explanation,
        List<String> allowedFiles,
        int maxChangedLines,
        List<String> plants,
        Benchmark benchmark) {

    /**
     * How the benchmark grades a reviewer on this habit: which files it is shown (the area), which problem
     * types count as the right diagnosis, and which "Class.method" locations count as the right place.
     */
    public record Benchmark(String area, List<String> types, List<String> locations) {
    }


    public String label() {
        return String.format("%02d %s", number, title);
    }
}
