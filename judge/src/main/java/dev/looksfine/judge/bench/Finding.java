package dev.looksfine.judge.bench;

import dev.looksfine.habits.source.JavaMethods;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;

/**
 * One problem a reviewer reported: the file, the method (or record) it's in, its type and why.
 * Scanners report a line instead of a method; {@link JavaMethods} turns it into one.
 */
public record Finding(String file, String method, String type, String why) {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** What came out of reading a reviewer's answer. {@code findings} is null when the answer wasn't valid. */
    public record Parsed(List<Finding> findings, String problem) {
        public boolean valid() {
            return findings != null;
        }
    }

    /**
     * Reads the findings out of a model's answer. Models wrap JSON in code fences, think out loud before it
     * (sometimes in &lt;think&gt; tags), or add a sentence after it, so this takes the last JSON object that has
     * a "findings" list. Anything else is an invalid answer, which counts as a miss.
     */
    public static Parsed parse(String answer) {
        if (answer == null || answer.isBlank()) {
            return new Parsed(null, "empty answer");
        }
        String text = answer.replaceAll("(?s)<think>.*?</think>", "");
        int key = text.lastIndexOf("\"findings\"");
        while (key >= 0) {
            for (int start = text.lastIndexOf('{', key); start >= 0; start = text.lastIndexOf('{', start - 1)) {
                int end = matchingBrace(text, start);
                if (end > key) {
                    try {
                        JsonNode node = JSON.readTree(text.substring(start, end + 1));
                        if (node.path("findings").isArray()) {
                            return new Parsed(read(node.path("findings")), null);
                        }
                    } catch (RuntimeException ignored) {
                        // Not valid JSON from here; try an earlier opening brace.
                    }
                }
            }
            key = text.lastIndexOf("\"findings\"", key - 1);
        }
        return new Parsed(null, "no JSON object with a \"findings\" list");
    }

    private static List<Finding> read(JsonNode list) {
        List<Finding> findings = new ArrayList<>();
        for (JsonNode item : list) {
            findings.add(new Finding(item.path("file").asString(""), item.path("method").asString(""),
                    item.path("type").asString(""), item.path("why").asString("")));
        }
        return findings;
    }

    /** Index of the brace closing the one at {@code start}, skipping strings; -1 if it never closes. */
    static int matchingBrace(String text, int start) {
        int depth = 0;
        boolean inString = false;
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    inString = false;
                }
            } else if (c == '"') {
                inString = true;
            } else if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return i;
            }
        }
        return -1;
    }
}
