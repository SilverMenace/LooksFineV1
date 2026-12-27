package dev.looksfine.habits.source;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the method (or record) a line belongs to, so a scanner's "file and line" can be graded like an AI
 * reviewer's "file and method", and lists a file's methods for the interview's code search. Not a Java parser: it tracks braces (skipping strings and comments) and treats
 * a block whose header has a name followed by "(" as a method, or a record. That is enough for the sample app.
 */
public final class JavaMethods {

    private static final Pattern NAME_BEFORE_PAREN = Pattern.compile("([A-Za-z_$][\\w$]*)\\s*\\(");
    private static final Set<String> NOT_METHODS = Set.of("if", "for", "while", "switch", "catch", "synchronized",
            "try", "return", "new", "throw", "else", "do", "super", "this");

    private record Block(String name, int startLine, int endLine) {
    }

    private JavaMethods() {
    }

    /**
     * The name of the innermost method or record containing the 1-based line. A method starts at its first
     * annotation, so a finding on an annotation belongs to it. Returns "" when the line is in neither, e.g. a field.
     */
    public static String at(String source, int line) {
        List<Block> blocks = blocks(source);
        Block best = null;
        for (Block block : blocks) {
            if (block.startLine() <= line && line <= block.endLine()
                    && (best == null || block.startLine() >= best.startLine())) {
                best = block;
            }
        }
        return best == null ? "" : best.name();
    }

    /** A method, constructor or record with its 1-based line range (from its first annotation to its closing brace). */
    public record Method(String name, int startLine, int endLine) {
    }

    /** Every method, constructor and record in the source, in order of where they start. */
    public static List<Method> methods(String source) {
        return blocks(source).stream()
                .map(block -> new Method(block.name(), block.startLine(), block.endLine()))
                .sorted(java.util.Comparator.comparingInt(Method::startLine))
                .toList();
    }

    private static List<Block> blocks(String source) {
        List<Block> blocks = new ArrayList<>();
        List<Object[]> open = new ArrayList<>(); // {name or null, start line}
        StringBuilder header = new StringBuilder();
        int headerLine = 1;
        int line = 1;
        int parens = 0;
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '\n') {
                line++;
                header.append(' ');
                continue;
            }
            if (c == '/' && i + 1 < source.length() && source.charAt(i + 1) == '/') {
                while (i + 1 < source.length() && source.charAt(i + 1) != '\n') {
                    i++;
                }
                continue;
            }
            if (c == '/' && i + 1 < source.length() && source.charAt(i + 1) == '*') {
                int end = source.indexOf("*/", i + 2);
                end = end < 0 ? source.length() - 2 : end;
                for (int j = i; j < end; j++) {
                    if (source.charAt(j) == '\n') {
                        line++;
                    }
                }
                i = end + 1;
                continue;
            }
            if (c == '"' || c == '\'') {
                boolean textBlock = c == '"' && source.startsWith("\"\"\"", i);
                String close = textBlock ? "\"\"\"" : String.valueOf(c);
                int j = i + close.length();
                while (j < source.length() && !source.startsWith(close, j)) {
                    if (source.charAt(j) == '\\') {
                        j++;
                    } else if (source.charAt(j) == '\n') {
                        line++;
                    }
                    j++;
                }
                i = j + close.length() - 1;
                header.append("\"\"");
                continue;
            }
            if (header.toString().isBlank() && !Character.isWhitespace(c)) {
                headerLine = line;
            }
            if (c == '(') {
                parens++;
            } else if (c == ')') {
                parens--;
            }
            if (c == '{' && parens == 0) {
                open.add(new Object[] {methodName(header.toString()), headerLine});
                header.setLength(0);
            } else if (c == '}' && parens == 0) {
                if (!open.isEmpty()) {
                    Object[] block = open.removeLast();
                    if (block[0] != null) {
                        blocks.add(new Block((String) block[0], (int) block[1], line));
                    }
                }
                header.setLength(0);
            } else if (c == ';' && parens == 0) {
                header.setLength(0);
            } else {
                header.append(c);
            }
        }
        return blocks;
    }

    /** The declared name if the header looks like a method, constructor or record; null otherwise. */
    private static String methodName(String header) {
        String text = header.replaceAll("@\\w+(\\.\\w+)*(\\s*\\([^)]*\\))?", " ").strip();
        if (text.contains("=") || text.contains("->") || text.startsWith(".")) {
            return null;
        }
        Matcher matcher = NAME_BEFORE_PAREN.matcher(text);
        if (!matcher.find()) {
            return null;
        }
        String name = matcher.group(1);
        if (NOT_METHODS.contains(name)) {
            return null;
        }
        String before = text.substring(0, matcher.start()).strip();
        if (before.isEmpty() && !Character.isUpperCase(name.charAt(0))) {
            return null; // a bare call like foo(...) { ... } doesn't exist in Java; skip oddities
        }
        return name;
    }
}
