package dev.looksfine.platform.interview;

import dev.looksfine.habits.source.JavaMethods;
import dev.looksfine.habits.source.SourceTree;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The retrieval half of the interview: splits the round's code into methods and ranks them against a query
 * with BM25, a plain word-overlap score that favours rare words. Identifiers are split at camel case, so
 * "findByIdForUpdate" matches "update". No embeddings: for one small app, words are enough, and every result
 * can be explained by the words it shares with the query.
 */
public final class CodeSearch {

    private static final Pattern WORD = Pattern.compile("[A-Z]+(?![a-z])|[A-Za-z][a-z0-9]*");
    private static final Set<String> IGNORED = Set.of("public", "private", "protected", "static", "final", "void",
            "return", "new", "this", "null", "true", "false", "import", "package", "class", "record", "string", "long",
            "int", "boolean", "var", "if", "else", "throw", "throws", "the", "and", "for", "of", "to", "a", "an", "is",
            "in", "it", "or", "be", "can", "with", "that", "com", "example", "payments", "java", "util", "get", "list");
    private static final double K1 = 1.2;
    private static final double B = 0.75;

    /** One method of the app: where it is and its exact text. */
    public record Chunk(String file, String className, String method, int startLine, int endLine, String code) {

        public String label() {
            return className + "." + method;
        }
    }

    public record Hit(Chunk chunk, double score) {
    }

    private final List<Chunk> chunks = new ArrayList<>();
    private final List<Map<String, Integer>> counts = new ArrayList<>();
    private final Map<String, Integer> documentFrequency = new HashMap<>();
    private double averageLength;

    public CodeSearch(SourceTree tree) {
        for (String path : tree.paths()) {
            if (!path.startsWith("src/main/java/") || !path.endsWith(".java")) {
                continue;
            }
            String source = tree.file(path);
            String[] lines = source.split("\n", -1);
            String className = path.substring(path.lastIndexOf('/') + 1, path.length() - ".java".length());
            for (JavaMethods.Method method : JavaMethods.methods(source)) {
                String code = String.join("\n", java.util.Arrays.copyOfRange(lines, method.startLine() - 1,
                        Math.min(lines.length, method.endLine())));
                add(new Chunk(path, className, method.name(), method.startLine(), method.endLine(), code));
            }
        }
        averageLength = counts.stream().mapToInt(c -> c.values().stream().mapToInt(Integer::intValue).sum())
                .average().orElse(1);
    }

    private void add(Chunk chunk) {
        Map<String, Integer> words = new HashMap<>();
        for (String word : words(chunk.className() + " " + chunk.code())) {
            words.merge(word, 1, Integer::sum);
        }
        words.keySet().forEach(word -> documentFrequency.merge(word, 1, Integer::sum));
        chunks.add(chunk);
        counts.add(words);
    }

    public List<Chunk> chunks() {
        return chunks;
    }

    /** The chunk for "file + method name", picking the longest if the name is overloaded. */
    public java.util.Optional<Chunk> find(String file, String method) {
        return chunks.stream().filter(c -> c.file().equals(file) && c.method().equals(method))
                .max(Comparator.comparingInt(c -> c.endLine() - c.startLine()));
    }

    /**
     * Methods that call the given one through a field named after its class ("transferService.receipt(...)"),
     * such as the endpoint that reaches it. Word overlap alone misses these: a three-line controller method
     * shares few words with anything. Requiring the class name keeps "result.receipt()" on a record from
     * counting. Unqualified calls from the same class aren't found; the sample app doesn't make any that matter.
     */
    public List<Chunk> callers(Chunk target) {
        Pattern call = Pattern.compile("(?i)\\b" + Pattern.quote(target.className()) + "\\.(?-i)"
                + Pattern.quote(target.method()) + "\\s*\\(");
        return chunks.stream().filter(c -> c != target && call.matcher(c.code()).find()).toList();
    }

    /**
     * The code to show next to the planted method: up to two of its callers, then the methods most like it (its
     * code plus the extra words), skipping methods inside it and one- or two-line ones.
     */
    public List<Chunk> related(Chunk planted, String extraWords, int limit) {
        List<Chunk> related = new ArrayList<>(callers(planted).stream().limit(Math.min(2, limit)).toList());
        Set<Chunk> skip = new java.util.HashSet<>(related);
        skip.add(planted);
        for (Hit hit : search(planted.code() + " " + extraWords, 30, skip)) {
            Chunk chunk = hit.chunk();
            boolean inside = chunk.file().equals(planted.file()) && chunk.startLine() >= planted.startLine()
                    && chunk.endLine() <= planted.endLine();
            boolean tiny = chunk.endLine() - chunk.startLine() < 2;
            if (!inside && !tiny && related.size() < limit) {
                related.add(chunk);
            }
        }
        return related;
    }

    /** The best-scoring chunks for the query, best first, leaving out the excluded ones. */
    public List<Hit> search(String query, int limit, Set<Chunk> exclude) {
        List<String> terms = words(query).stream().distinct().toList();
        List<Hit> hits = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            if (exclude.contains(chunks.get(i))) {
                continue;
            }
            Map<String, Integer> words = counts.get(i);
            int length = words.values().stream().mapToInt(Integer::intValue).sum();
            double score = 0;
            for (String term : terms) {
                Integer frequency = words.get(term);
                if (frequency == null) {
                    continue;
                }
                int containing = documentFrequency.get(term);
                double idf = Math.log(1 + (chunks.size() - containing + 0.5) / (containing + 0.5));
                score += idf * frequency * (K1 + 1) / (frequency + K1 * (1 - B + B * length / averageLength));
            }
            if (score > 0) {
                hits.add(new Hit(chunks.get(i), score));
            }
        }
        hits.sort(Comparator.comparingDouble(Hit::score).reversed());
        return hits.subList(0, Math.min(limit, hits.size()));
    }

    static List<String> words(String text) {
        List<String> words = new ArrayList<>();
        Matcher matcher = WORD.matcher(text);
        while (matcher.find()) {
            String word = matcher.group().toLowerCase(Locale.ROOT);
            if (word.length() > 1 && !IGNORED.contains(word)) {
                words.add(word);
            }
        }
        return words;
    }
}
