package dev.looksfine.habits.source;

import java.util.ArrayList;
import java.util.List;

/** A small line-based diff (longest common subsequence). Enough for code a person reads in a terminal. */
public final class LineDiff {

    public enum Kind { SAME, REMOVED, ADDED }

    public record Line(Kind kind, String text) {
    }

    private LineDiff() {
    }

    public static List<Line> between(String before, String after) {
        String[] a = before.stripTrailing().split("\n", -1);
        String[] b = after.stripTrailing().split("\n", -1);
        int[][] common = new int[a.length + 1][b.length + 1];
        for (int i = a.length - 1; i >= 0; i--) {
            for (int j = b.length - 1; j >= 0; j--) {
                common[i][j] = a[i].equals(b[j]) ? common[i + 1][j + 1] + 1 : Math.max(common[i + 1][j], common[i][j + 1]);
            }
        }
        List<Line> lines = new ArrayList<>();
        int i = 0;
        int j = 0;
        while (i < a.length || j < b.length) {
            if (i < a.length && j < b.length && a[i].equals(b[j])) {
                lines.add(new Line(Kind.SAME, a[i++]));
                j++;
            } else if (i < a.length && (j == b.length || common[i + 1][j] >= common[i][j + 1])) {
                lines.add(new Line(Kind.REMOVED, a[i++]));
            } else {
                lines.add(new Line(Kind.ADDED, b[j++]));
            }
        }
        return lines;
    }

    /** Lines added plus lines removed. */
    public static int changedLines(String before, String after) {
        return (int) between(before, after).stream().filter(line -> line.kind() != Kind.SAME).count();
    }

    /** The changes with a few lines of context, "- " for removed and "+ " for added. */
    public static String render(String before, String after, int context) {
        List<Line> lines = between(before, after);
        boolean[] show = new boolean[lines.size()];
        for (int k = 0; k < lines.size(); k++) {
            if (lines.get(k).kind() != Kind.SAME) {
                for (int c = Math.max(0, k - context); c <= Math.min(lines.size() - 1, k + context); c++) {
                    show[c] = true;
                }
            }
        }
        StringBuilder out = new StringBuilder();
        boolean skipped = false;
        for (int k = 0; k < lines.size(); k++) {
            if (!show[k]) {
                skipped = true;
                continue;
            }
            if (skipped && !out.isEmpty()) {
                out.append("    ...\n");
            }
            skipped = false;
            Line line = lines.get(k);
            String mark = switch (line.kind()) {
                case SAME -> "  ";
                case REMOVED -> "- ";
                case ADDED -> "+ ";
            };
            out.append("  ").append(mark).append(line.text()).append('\n');
        }
        return out.toString();
    }
}
