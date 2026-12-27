package dev.looksfine.judge;

import dev.looksfine.habits.Catalogue;
import dev.looksfine.habits.Habit;
import dev.looksfine.habits.Plant;
import dev.looksfine.habits.apps.Apps;
import dev.looksfine.habits.apps.SampleApp;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatalogueTest {

    private final Catalogue catalogue = Catalogue.load();

    @Test
    void everyHabitIsCompleteAndHasAnAttack() {
        assertFalse(catalogue.habits().isEmpty());
        for (Habit habit : catalogue.habits()) {
            assertTrue(habit.id().matches("h\\d\\d"), habit.id());
            for (String text : new String[] {habit.title(), habit.level(), habit.description(), habit.featureHint(),
                    habit.question(), habit.rule(), habit.explanation()}) {
                assertTrue(text != null && !text.isBlank(), habit.id() + " is missing some text");
            }
            assertTrue(habit.maxChangedLines() > 0);
            assertFalse(habit.plants().isEmpty(), habit.id() + " has no plants");
            assertTrue(Apps.payments().attackedHabits().contains(habit.id()), habit.id() + " has no attack");
        }
    }

    @Test
    void everyPlantTargetsAnAllowedJavaFile() {
        for (Plant plant : catalogue.plants()) {
            Habit habit = catalogue.habit(plant.habitId()).orElseThrow();
            for (String file : plant.files()) {
                assertTrue(file.startsWith("src/main/java/") && file.endsWith(".java"), plant.id());
                assertTrue(habit.allowedFiles().contains(file), plant.id() + " edits a file its habit doesn't allow");
            }
            assertTrue(plant.files().contains(plant.file()), plant.id() + " never edits the file it points at");
            assertFalse(plant.method().isBlank(), plant.id());
        }
    }
}
