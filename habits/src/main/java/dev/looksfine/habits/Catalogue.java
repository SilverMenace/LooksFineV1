package dev.looksfine.habits;

import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Loads one sample app's habits and plants from the classpath (habits/src/main/resources/catalogue/&lt;app&gt;). */
public final class Catalogue {

    private final List<Habit> habits;
    private final List<Plant> plants;

    private Catalogue(List<Habit> habits, List<Plant> plants) {
        this.habits = habits;
        this.plants = plants;
    }

    /** The payments app's catalogue, the default. */
    public static Catalogue load() {
        return load("payments");
    }

    public static Catalogue load(String app) {
        String base = "catalogue/" + app + "/";
        JsonMapper json = JsonMapper.builder().build();
        List<Habit> habits = new ArrayList<>();
        List<Plant> plants = new ArrayList<>();
        for (String dir : read(base + "index.txt").lines().map(String::trim)
                .filter(line -> !line.isEmpty() && !line.startsWith("#")).toList()) {
            Habit habit = json.readValue(read(base + dir + "/habit.json"), Habit.class);
            habits.add(habit);
            for (String plantId : habit.plants()) {
                Plant plant = Plant.parse(habit.id() + "-" + plantId, read(base + dir + "/plant-" + plantId + ".txt"));
                if (!plant.habitId().equals(habit.id())) {
                    throw new IllegalStateException("Plant " + plant.id() + " says it belongs to " + plant.habitId());
                }
                plants.add(plant);
            }
        }
        return new Catalogue(List.copyOf(habits), List.copyOf(plants));
    }

    public List<Habit> habits() {
        return habits;
    }

    public List<Plant> plants() {
        return plants;
    }

    public List<Plant> plantsOf(String habitId) {
        return plants.stream().filter(plant -> plant.habitId().equals(habitId)).toList();
    }

    public Optional<Habit> habit(String id) {
        return habits.stream().filter(habit -> habit.id().equals(id)).findFirst();
    }

    public Optional<Habit> habitNumber(int number) {
        return habits.stream().filter(habit -> habit.number() == number).findFirst();
    }

    public Optional<Plant> plant(String id) {
        return plants.stream().filter(plant -> plant.id().equals(id)).findFirst();
    }

    private static String read(String resource) {
        try (InputStream in = Catalogue.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("Missing catalogue file: " + resource);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
