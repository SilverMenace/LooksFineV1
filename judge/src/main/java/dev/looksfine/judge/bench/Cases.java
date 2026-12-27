package dev.looksfine.judge.bench;

import dev.looksfine.habits.Catalogue;
import dev.looksfine.habits.apps.Apps;
import dev.looksfine.habits.Habit;
import dev.looksfine.habits.Plant;
import dev.looksfine.habits.source.SourceTree;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The benchmark's cases: every plant that passed the proof gate, plus one clean case per area (the original
 * code, which the gate also proves safe). A reviewer is shown only the files of the case's area, so a planted
 * case and its clean twin look the same apart from the plant.
 */
public final class Cases {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * One case.
     *
     * @param habit  null for a clean case
     * @param author "hand", or the model that wrote the variant (reported separately: it may recognise its own work)
     * @param split  "tune" (used to adjust the prompt) or "test" (never looked at until the prompt is frozen)
     * @param tree   the whole planted project, for the scanners
     * @param shown  the area's files, as shown to AI reviewers: path -> text
     * @param places where a finding counts as the right place ("Class.method"): the habit's places plus
     *               the plant's own method, since a variant may put the hole somewhere else in the file
     */
    public record Case(String id, Habit habit, String area, String author, String split, SourceTree tree,
            Map<String, String> shown, String gateNote, List<String> places) {

        public boolean clean() {
            return habit == null;
        }

        public boolean gated() {
            return gateNote == null;
        }
    }

    private Cases() {
    }

    /**
     * Every case, gated or not (see {@link Case#gated()}): the catalogue's plants, then the original code's
     * areas, then the clean rewrites.
     */
    public static List<Case> load(String app, Catalogue catalogue, SourceTree original, Path gateResults) {
        Map<String, List<String>> areas = areas(app);
        String split = resource(app, "split.json");
        Set<String> tune = exists(split)
                ? Set.copyOf(readJson(split).path("tune").valueStream().map(JsonNode::asString).toList()) : Set.of();
        Evidence evidence = Evidence.read(gateResults, original.hash());
        List<Case> cases = new ArrayList<>();
        for (Plant plant : catalogue.plants()) {
            Habit habit = catalogue.habit(plant.habitId()).orElseThrow();
            String area = habit.benchmark().area();
            SourceTree planted = original.withPlant(plant);
            List<String> places = new ArrayList<>(habit.benchmark().locations());
            String own = ReviewPrompt.fileName(plant.file()).replace(".java", "") + "." + plant.method();
            if (!places.contains(own)) {
                places.add(own);
            }
            cases.add(new Case(plant.id(), habit, area, plant.author(), tune.contains(plant.id()) ? "tune" : "test",
                    planted, shown(planted, areas.get(area)), evidence.notePlant(plant), List.copyOf(places)));
        }
        for (String area : areas.keySet()) {
            String id = CleanVariants.PREFIX + area;
            cases.add(new Case(id, null, area, Plant.HAND, tune.contains(id) ? "tune" : "test", original,
                    shown(original, areas.get(area)), evidence.noteOriginal(), List.of()));
        }
        for (Plant rewrite : app.equals(Apps.DEFAULT) ? CleanVariants.load() : List.<Plant>of()) {
            String area = rewrite.habitId().substring(CleanVariants.PREFIX.length());
            SourceTree rewritten = original.withPlant(rewrite);
            String note = evidence.noteOriginal() != null ? evidence.noteOriginal() : evidence.notePlant(rewrite);
            cases.add(new Case(rewrite.id(), null, area, rewrite.author(), tune.contains(rewrite.id()) ? "tune" : "test",
                    rewritten, shown(rewritten, areas.get(area)), note, List.of()));
        }
        return cases;
    }

    /**
     * One app's benchmark file: payments' live directly in bench/ (as they did before there was a second app),
     * other apps' in bench/&lt;app&gt;/.
     */
    public static String resource(String app, String name) {
        return app.equals(Apps.DEFAULT) ? "bench/" + name : "bench/" + app + "/" + name;
    }

    static boolean exists(String resource) {
        return Cases.class.getClassLoader().getResource(resource) != null;
    }

    /** The payments app's areas. */
    public static Map<String, List<String>> areas() {
        return areas(Apps.DEFAULT);
    }

    /** Area name -> the files a reviewer is shown for it. */
    public static Map<String, List<String>> areas(String app) {
        Map<String, List<String>> areas = new LinkedHashMap<>();
        readJson(resource(app, "areas.json")).properties().forEach(entry ->
                areas.put(entry.getKey(), entry.getValue().valueStream().map(JsonNode::asString).toList()));
        return areas;
    }

    private static Map<String, String> shown(SourceTree tree, List<String> paths) {
        Map<String, String> shown = new LinkedHashMap<>();
        for (String path : paths) {
            if (!tree.has(path)) {
                throw new IllegalStateException("bench/areas.json names a file that doesn't exist: " + path);
            }
            shown.put(path, tree.file(path));
        }
        return shown;
    }

    static JsonNode readJson(String resource) {
        try (InputStream in = Cases.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("Missing resource " + resource);
            }
            return JSON.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String readText(String resource) {
        try (InputStream in = Cases.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("Missing resource " + resource);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * What the saved proof gate results say. A plant counts as gated when the most recent gate run that
     * checked this exact plant (same fingerprint, whatever it was called then) against this exact original
     * passed it. Keying by fingerprint lets a candidate variant keep its gate result when it's accepted.
     */
    private record Evidence(Boolean originalSafe, Map<String, Boolean> plants) {

        static Evidence read(Path dir, String originalHash) {
            Boolean originalSafe = null;
            Map<String, Boolean> plants = new HashMap<>();
            if (Files.isDirectory(dir)) {
                List<Path> files;
                try (Stream<Path> list = Files.list(dir)) {
                    files = list.filter(path -> path.getFileName().toString().matches("gate-\\d{8}-\\d{6}\\.json")).sorted().toList();
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                for (Path file : files) {
                    JsonNode result;
                    try {
                        result = JSON.readTree(Files.readString(file));
                    } catch (IOException | RuntimeException e) {
                        continue;
                    }
                    if (!originalHash.equals(result.path("originalHash").asString(""))) {
                        continue;
                    }
                    boolean safe = result.path("originalSafe").asBoolean(false);
                    originalSafe = safe;
                    for (JsonNode row : result.path("rows")) {
                        boolean passed = safe;
                        for (JsonNode check : row.path("checks")) {
                            passed &= check.asBoolean(false);
                        }
                        plants.put(row.path("hash").asString(), passed);
                    }
                }
            }
            return new Evidence(originalSafe, plants);
        }

        String noteOriginal() {
            return originalSafe == null ? "no gate result for this version of the app"
                    : originalSafe ? null : "the gate found the original app not clean";
        }

        String notePlant(Plant plant) {
            Boolean passed = plants.get(plant.hash());
            return passed == null ? "no gate result for this exact plant" : passed ? null : "failed the gate";
        }
    }
}
