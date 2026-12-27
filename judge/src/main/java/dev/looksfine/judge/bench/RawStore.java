package dev.looksfine.judge.bench;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Every raw answer, one file each: {@code raw/<prompt hash>/<reviewer>/<case>/run-<n>.json}. A file is written
 * whole or not at all (written aside, then moved into place), so a run stopped at any moment leaves only
 * complete answers, and a restarted run skips them. The report is computed from these files alone.
 */
public final class RawStore {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Path root;

    public RawStore(Path resultsDir) {
        this.root = resultsDir.resolve("raw");
    }

    public Path path(String promptHash, String reviewer, String caseId, int run) {
        return root.resolve(promptHash).resolve(safe(reviewer)).resolve(safe(caseId)).resolve("run-" + run + ".json");
    }

    public boolean has(String promptHash, String reviewer, String caseId, int run) {
        return Files.isRegularFile(path(promptHash, reviewer, caseId, run));
    }

    public void save(String promptHash, String reviewer, String caseId, int run, Map<String, Object> record) {
        Path target = path(promptHash, reviewer, caseId, run);
        try {
            Files.createDirectories(target.getParent());
            Path temp = target.resolveSibling(target.getFileName() + ".part");
            Files.writeString(temp, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(record));
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public Optional<JsonNode> read(String promptHash, String reviewer, String caseId, int run) {
        Path file = path(promptHash, reviewer, caseId, run);
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            return Optional.of(JSON.readTree(Files.readString(file)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Reviewers that have at least one saved answer for this prompt, sorted. */
    public List<String> reviewers(String promptHash) {
        Path dir = root.resolve(promptHash);
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> list = Files.list(dir)) {
            List<String> names = new ArrayList<>(list.filter(Files::isDirectory).map(path -> path.getFileName().toString()).toList());
            names.sort(null);
            return names;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String safe(String name) {
        if (!name.matches("[A-Za-z0-9._-]+")) {
            throw new IllegalArgumentException("Unexpected name: " + name);
        }
        return name;
    }
}
