package dev.looksfine.platform;

import dev.looksfine.habits.Catalogue;
import dev.looksfine.habits.Habit;
import dev.looksfine.habits.Plant;
import dev.looksfine.habits.Scoring;
import dev.looksfine.habits.apps.Apps;
import dev.looksfine.habits.apps.SampleApp;
import dev.looksfine.habits.source.PlayerFiles;
import dev.looksfine.habits.source.SourceTree;
import dev.looksfine.platform.web.ApiException;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/** The game's fixed content: each sample app's catalogue and sources, and the scoring rules. */
@Component
public class Content {

    /** One sample app as the game sees it. */
    public record App(String id, String description, Catalogue catalogue, SourceTree original,
            Map<String, String> testFiles) {

        /** The code a round's player is given: the original with the round's plant (if any) applied. */
        public SourceTree given(String plantId) {
            return plantId == null ? original : original.withPlant(plant(plantId));
        }

        public Habit habit(String id) {
            return catalogue.habit(id).orElseThrow(() -> new IllegalStateException("Unknown habit " + id));
        }

        public Plant plant(String id) {
            return catalogue.plant(id).orElseThrow(() -> new IllegalStateException("Unknown plant " + id));
        }

        /** The habits that have at least one plant, in catalogue order. */
        public List<Habit> playable() {
            return catalogue.habits().stream().filter(habit -> !catalogue.plantsOf(habit.id()).isEmpty()).toList();
        }
    }

    private final Map<String, App> apps = new LinkedHashMap<>();
    private final Scoring scoring = new Scoring();

    public Content(PlatformProperties properties) {
        Path targets = Path.of(properties.targets());
        for (SampleApp<?> app : Apps.all()) {
            Path project = targets.resolve(app.id());
            if (!Files.isDirectory(project)) {
                continue; // an app whose sources aren't deployed here simply isn't offered
            }
            apps.put(app.id(), new App(app.id(), app.description(), app.catalogue(), SourceTree.load(project),
                    readTests(project.resolve("src/test/java"), project)));
        }
        if (!apps.containsKey(Apps.DEFAULT)) {
            throw new IllegalStateException("The payments app's sources aren't in " + targets);
        }
    }

    public List<App> apps() {
        return List.copyOf(apps.values());
    }

    /** The app by id, or 404 for an app this server doesn't have. Null means the default, payments. */
    public App app(String id) {
        App app = apps.get(id == null ? Apps.DEFAULT : id);
        if (app == null) {
            throw ApiException.notFound("App");
        }
        return app;
    }

    public Scoring scoring() {
        return scoring;
    }

    /**
     * The project's default tests, shown read-only so players can see what "all tests pass" means. Tagged
     * tests (parallel, safety) are left out: see {@link PlayerFiles}.
     */
    private static Map<String, String> readTests(Path dir, Path project) {
        Map<String, String> files = new TreeMap<>();
        if (!Files.isDirectory(dir)) {
            return files;
        }
        try (Stream<Path> paths = Files.walk(dir)) {
            for (Path path : paths.filter(p -> p.toString().endsWith(".java")).toList()) {
                String relative = project.relativize(path).toString().replace('\\', '/');
                String text = Files.readString(path);
                if (!PlayerFiles.hidden(relative, text)) {
                    files.put(relative, text);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return files;
    }
}
