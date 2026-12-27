package dev.looksfine.habits.apps.clinic;

import dev.looksfine.habits.apps.Apps;
import dev.looksfine.habits.apps.SampleApp;
import dev.looksfine.habits.Habit;
import dev.looksfine.habits.Plant;
import dev.looksfine.habits.source.SourceTree;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClinicAppTest {

    @Test
    void clinicIsRegistered() {
        SampleApp<?> app = Apps.get("clinic");
        assertInstanceOf(ClinicApp.class, app);
        assertEquals("clinic", app.id());
        assertTrue(Apps.all().stream().anyMatch(a -> a.id().equals("payments")));
        assertEquals("payments", Apps.get(null).id());
    }

    @Test
    void everyClinicHabitHasOneAttackAndItsPlantsApply() {
        ClinicApp app = new ClinicApp();
        List<String> habits = app.catalogue().habits().stream().map(Habit::id).toList();
        assertEquals(habits, app.attackedHabits(), "one attack per habit, in catalogue order");
        assertFalse(habits.contains("h03"), "the clinic has no habit 3");
        SourceTree original = SourceTree.load(Path.of("../targets/clinic"));
        for (Plant plant : app.catalogue().plants()) {
            SourceTree planted = original.withPlant(plant);
            assertFalse(planted.changedFrom(original).isEmpty(), plant.id() + " changes nothing");
            Habit habit = app.catalogue().habit(plant.habitId()).orElseThrow();
            for (String file : plant.files()) {
                assertTrue(habit.allowedFiles().contains(file), plant.id() + " touches " + file);
            }
        }
    }

    @Test
    void unknownAppIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> Apps.get("nope"));
    }
}
