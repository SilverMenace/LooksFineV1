package dev.looksfine.habits.source;

import dev.looksfine.habits.Plant;

import java.util.ArrayList;
import java.util.List;

/**
 * Decides whether a player pointed at the planted code: the right file, and a line within a few lines
 * of what the plant changed (in the code the player was given).
 */
public final class Placement {

    public static final int WINDOW = 8;

    private Placement() {
    }

    public static boolean isRightPlace(SourceTree original, Plant plant, String file, int line) {
        if (file == null || !plant.files().contains(file)) {
            return false;
        }
        SourceTree planted = original.withPlant(plant);
        for (int changed : changedLines(original.file(file), planted.file(file))) {
            if (Math.abs(changed - line) <= WINDOW) {
                return true;
            }
        }
        return false;
    }

    /** 1-based line numbers, in the "after" text, where lines were added or removed. */
    static List<Integer> changedLines(String before, String after) {
        List<Integer> lines = new ArrayList<>();
        int afterLine = 1;
        for (LineDiff.Line line : LineDiff.between(before, after)) {
            switch (line.kind()) {
                case SAME -> afterLine++;
                case ADDED -> lines.add(afterLine++);
                case REMOVED -> lines.add(afterLine);
            }
        }
        return lines;
    }
}
