package dev.looksfine.habits.source;

import dev.looksfine.habits.Plant;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * The app's main Java sources (everything under src/main/java), as path -> text.
 * Paths are relative to the project root, e.g. "src/main/java/com/example/payments/Foo.java".
 */
public final class SourceTree {

    public static final String ROOT = "src/main/java/";
    private static final long MAX_FILE_BYTES = 200_000;
    private static final long MAX_TOTAL_BYTES = 2_000_000;

    private final Map<String, String> files;

    private SourceTree(Map<String, String> files) {
        this.files = files;
    }

    /** Reads the trusted original sources from a project folder. */
    public static SourceTree load(Path project) {
        List<String> problems = new ArrayList<>();
        SourceTree tree = read(project, problems);
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Original sources are unreadable: " + problems);
        }
        return tree;
    }

    /**
     * Reads a player's sources and checks them against the original. Players may only change existing
     * .java files under src/main/java: no new files, no deleted files, no links. Anything else in the
     * folder (build file, tests, config) is ignored, because the build always uses the originals.
     */
    public static Submission submission(Path project, SourceTree original) {
        List<String> problems = new ArrayList<>();
        SourceTree candidate = read(project, problems);
        for (String path : candidate.files.keySet()) {
            if (!original.files.containsKey(path)) {
                problems.add("New file " + path + " (you can only change files that already exist)");
            }
        }
        for (String path : original.files.keySet()) {
            if (!candidate.files.containsKey(path)) {
                problems.add("Missing file " + path + " (put it back; you can change files but not delete them)");
            }
        }
        return new Submission(candidate, problems);
    }

    public record Submission(SourceTree tree, List<String> problems) {
        public boolean valid() {
            return problems.isEmpty();
        }
    }

    private static SourceTree read(Path project, List<String> problems) {
        Path root = project.resolve(ROOT);
        Map<String, String> files = new TreeMap<>();
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            problems.add("There is no " + ROOT + " folder");
            return new SourceTree(files);
        }
        long total = 0;
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : paths.toList()) {
                String relative = ROOT + root.relativize(path).toString().replace('\\', '/');
                if (Files.isSymbolicLink(path)) {
                    problems.add("Link " + relative + " is not allowed");
                } else if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                } else if (!relative.endsWith(".java")) {
                    problems.add("File " + relative + " is not a .java file");
                } else if (Files.size(path) > MAX_FILE_BYTES) {
                    problems.add("File " + relative + " is too big");
                } else {
                    total += Files.size(path);
                    files.put(relative, Files.readString(path, StandardCharsets.UTF_8));
                }
            }
        } catch (IOException e) {
            problems.add("Could not read the sources: " + e.getMessage());
        }
        if (total > MAX_TOTAL_BYTES) {
            problems.add("The sources are too big");
        }
        return new SourceTree(files);
    }

    public SourceTree withPlant(Plant plant) {
        Map<String, String> copy = new TreeMap<>(files);
        copy.putAll(plant.applyTo(files));
        return new SourceTree(copy);
    }

    /** A fingerprint of every file's path and text, so results can say exactly which code they are about. */
    public String hash() {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            for (Map.Entry<String, String> entry : files.entrySet()) {
                digest.update(entry.getKey().getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
                digest.update(entry.getValue().getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
            }
            return java.util.HexFormat.of().formatHex(digest.digest(), 0, 8);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Every path in the tree, sorted. */
    public List<String> paths() {
        return List.copyOf(files.keySet());
    }

    /** A copy of this tree with some files replaced, e.g. a player's edits. Unknown paths are rejected. */
    public Submission withEdits(Map<String, String> edits) {
        List<String> problems = new ArrayList<>();
        Map<String, String> copy = new TreeMap<>(files);
        long total = 0;
        for (Map.Entry<String, String> edit : edits.entrySet()) {
            if (!files.containsKey(edit.getKey())) {
                problems.add("You can only change files that already exist: " + edit.getKey());
            } else if (edit.getValue() == null || edit.getValue().length() > MAX_FILE_BYTES) {
                problems.add("File " + edit.getKey() + " is empty or too big");
            } else {
                copy.put(edit.getKey(), edit.getValue());
                total += edit.getValue().length();
            }
        }
        if (total > MAX_TOTAL_BYTES) {
            problems.add("The sources are too big");
        }
        return new Submission(new SourceTree(copy), problems);
    }

    public String file(String path) {
        return files.get(path);
    }

    public boolean has(String path) {
        return files.containsKey(path);
    }

    /** Paths whose text differs from the other tree. */
    public List<String> changedFrom(SourceTree other) {
        List<String> changed = new ArrayList<>();
        for (Map.Entry<String, String> entry : files.entrySet()) {
            if (!entry.getValue().equals(other.files.get(entry.getKey()))) {
                changed.add(entry.getKey());
            }
        }
        return changed;
    }

    /** Writes just the java files, relative to {@code dir} (i.e. dir/com/example/...). */
    public void writeTo(Path dir) {
        write(dir, ROOT.length(), null);
    }

    /** Writes the files under {@code project}/src/main/java, all with the same timestamp. */
    public void writeProject(Path project, FileTime stamp) {
        write(project, 0, stamp);
    }

    private void write(Path dir, int stripPrefix, FileTime stamp) {
        try {
            for (Map.Entry<String, String> entry : files.entrySet()) {
                Path target = dir.resolve(entry.getKey().substring(stripPrefix));
                Files.createDirectories(target.getParent());
                Files.writeString(target, entry.getValue(), StandardCharsets.UTF_8);
                if (stamp != null) {
                    Files.setLastModifiedTime(target, stamp);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
