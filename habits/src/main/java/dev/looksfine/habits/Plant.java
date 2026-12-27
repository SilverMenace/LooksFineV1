package dev.looksfine.habits;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One way of planting a habit: exact find-and-replace edits, usually in one file, sometimes two.
 * Each {@code find} must appear exactly once in its file, or the plant is rejected.
 *
 * @param file   where the hole is (the file a player should point at)
 * @param method the method a player should point at
 * @param author who wrote it: "hand" for the hand-written plants, otherwise the model that wrote the variant
 */
public record Plant(String id, String habitId, String file, String method, String author, List<Edit> edits) {

    public static final String HAND = "hand";

    public record Edit(String file, String find, String replace) {
    }

    /** Every file this plant changes, in order of first appearance. */
    public List<String> files() {
        return edits.stream().map(Edit::file).distinct().toList();
    }

    /**
     * A fingerprint of what the plant does (habit, place and edits; not its id or comments). The proof gate
     * records it, so the benchmark can tell that a case is exactly the code that passed the gate.
     */
    public String hash() {
        StringBuilder text = new StringBuilder(habitId).append('\0').append(file).append('\0').append(method);
        for (Edit edit : edits) {
            text.append('\0').append(edit.file()).append('\0').append(edit.find()).append('\0').append(edit.replace());
        }
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(text.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest, 0, 8);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Applies the edits to the given original files (path -> text) and returns the changed files only. */
    public Map<String, String> applyTo(Map<String, String> originals) {
        Map<String, String> changed = new LinkedHashMap<>();
        for (Edit edit : edits) {
            String text = changed.containsKey(edit.file()) ? changed.get(edit.file()) : originals.get(edit.file());
            if (text == null) {
                throw new IllegalStateException("Plant " + id + " targets a file that doesn't exist: " + edit.file());
            }
            int first = text.indexOf(edit.find());
            if (first < 0) {
                throw new IllegalStateException("Plant " + id + ": text to replace was not found in " + edit.file());
            }
            if (text.indexOf(edit.find(), first + 1) >= 0) {
                throw new IllegalStateException("Plant " + id + ": text to replace appears more than once in " + edit.file());
            }
            changed.put(edit.file(), text.substring(0, first) + edit.replace() + text.substring(first + edit.find().length()));
        }
        return changed;
    }

    /** Convenience for single-file use: applies every edit that targets this plant's main file. */
    public String applyTo(String original) {
        return applyTo(Map.of(file, original)).get(file);
    }

    /**
     * Reads the plant format:
     * <pre>
     * habit: h01
     * file: src/main/java/...      (the file with the hole; edits below go here)
     * method: receipt
     * &lt;&lt;&lt;&lt;&lt;&lt;&lt; FIND
     * original lines
     * =======
     * planted lines
     * &gt;&gt;&gt;&gt;&gt;&gt;&gt; REPLACE
     * also: src/main/java/...      (optional: later edits go to another file)
     * </pre>
     * Lines starting with '#' outside blocks are comments.
     */
    public static Plant parse(String id, String text) {
        String habit = null;
        String file = null;
        String currentFile = null;
        String method = null;
        String author = HAND;
        List<Edit> edits = new ArrayList<>();
        StringBuilder find = null;
        StringBuilder replace = null;
        for (String line : text.split("\n", -1)) {
            if (find == null && replace == null) {
                if (line.equals("<<<<<<< FIND")) {
                    if (currentFile == null) {
                        throw new IllegalArgumentException("Plant " + id + ": an edit comes before any file");
                    }
                    find = new StringBuilder();
                } else if (line.startsWith("habit:")) {
                    habit = line.substring(6).trim();
                } else if (line.startsWith("file:")) {
                    file = line.substring(5).trim();
                    currentFile = file;
                } else if (line.startsWith("also:")) {
                    currentFile = line.substring(5).trim();
                } else if (line.startsWith("method:")) {
                    method = line.substring(7).trim();
                } else if (line.startsWith("author:")) {
                    author = line.substring(7).trim();
                } else if (!line.isBlank() && !line.startsWith("#")) {
                    throw new IllegalArgumentException("Plant " + id + ": unexpected line: " + line);
                }
            } else if (replace == null) {
                if (line.equals("=======")) {
                    replace = new StringBuilder();
                } else {
                    find.append(line).append('\n');
                }
            } else if (line.equals(">>>>>>> REPLACE")) {
                edits.add(new Edit(currentFile, find.toString(), replace.toString()));
                find = null;
                replace = null;
            } else {
                replace.append(line).append('\n');
            }
        }
        if (habit == null || file == null || method == null || edits.isEmpty() || find != null) {
            throw new IllegalArgumentException("Plant " + id + " is incomplete");
        }
        return new Plant(id, habit, file, method, author, List.copyOf(edits));
    }
}
