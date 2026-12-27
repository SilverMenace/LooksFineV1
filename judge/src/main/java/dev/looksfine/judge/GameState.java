package dev.looksfine.judge;

import dev.looksfine.habits.kit.Exchange;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Rounds played so far. Kept in a Docker volume rather than the player's folder, so the answer
 * (which habit and plant a round uses) isn't sitting next to the code.
 */
final class GameState {

    public int currentRound;
    public List<Round> rounds = new ArrayList<>();

    static final class Round {
        public int number;
        public String mode;
        public String habitId;
        public String plantId;
        public String folder;
        public Instant startedAt;
        public List<Instant> hints = new ArrayList<>();
        public String story;
        public List<Exchange> plantedEvidence = new ArrayList<>();
        public List<Attempt> attempts = new ArrayList<>();
        public Instant finishedAt;
        public String outcome;

        boolean finished() {
            return finishedAt != null;
        }

        boolean clean() {
            return plantId == null;
        }

        Duration elapsed() {
            return Duration.between(startedAt, finished() ? finishedAt : Instant.now());
        }
    }

    static final class Attempt {
        public Instant at;
        public boolean claimedHole;
        public String file;
        public String method;
        public String explanation;
        public boolean placeCorrect;
        public boolean passed;
        public String headline;
        public List<Exchange> evidence = new ArrayList<>();
        /** What the attack found on this attempt, in a sentence ("Refunds stopped at the fee..."). */
        public String attackSummary;
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    static GameState load(Path file) {
        if (!Files.exists(file)) {
            return new GameState();
        }
        try {
            return JSON.readValue(Files.readString(file), GameState.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    void save(Path file) {
        try {
            Files.createDirectories(file.getParent());
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temp, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(this));
            Files.move(temp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    Round current() {
        return rounds.stream().filter(round -> round.number == currentRound).findFirst().orElse(null);
    }
}
