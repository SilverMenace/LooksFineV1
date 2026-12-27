package dev.looksfine.judge.bench;

import dev.looksfine.habits.Plant;

import java.util.ArrayList;
import java.util.List;

/**
 * Clean rewrites for the benchmark: the same feature written differently, still safe. They use the plant format
 * with {@code habit: clean-<area>}, live in bench/clean (listed in index.txt), and must pass the proof gate's
 * clean mode: builds, tests pass, every attack still fails. Without them, the only clean cases would be the
 * original code, and a reviewer could learn "the original is fine".
 */
public final class CleanVariants {

    public static final String PREFIX = "clean-";
    public static final int MAX_CHANGED_LINES = 24;

    private CleanVariants() {
    }

    public static List<Plant> load() {
        List<Plant> plants = new ArrayList<>();
        for (String id : Cases.readText("bench/clean/index.txt").lines().map(String::strip)
                .filter(line -> !line.isEmpty() && !line.startsWith("#")).toList()) {
            Plant plant = Plant.parse(id, Cases.readText("bench/clean/" + id + ".txt"));
            String area = plant.habitId().startsWith(PREFIX) ? plant.habitId().substring(PREFIX.length()) : "";
            if (!Cases.areas().containsKey(area)) {
                throw new IllegalStateException("Clean rewrite " + id + " must say habit: clean-<area>, with a known area");
            }
            plants.add(plant);
        }
        return plants;
    }
}
