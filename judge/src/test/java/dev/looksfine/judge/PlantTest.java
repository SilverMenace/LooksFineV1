package dev.looksfine.judge;

import dev.looksfine.habits.Plant;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PlantTest {

    private static final String PLANT = """
            # comment
            habit: h99
            file: src/main/java/Foo.java
            method: bar
            <<<<<<< FIND
                return checked(x);
            =======
                return x;
            >>>>>>> REPLACE
            """;

    @Test
    void parsesHeaderAndEdits() {
        Plant plant = Plant.parse("h99-a", PLANT);
        assertEquals("h99", plant.habitId());
        assertEquals("src/main/java/Foo.java", plant.file());
        assertEquals("bar", plant.method());
        assertEquals(1, plant.edits().size());
        assertEquals("    return checked(x);\n", plant.edits().getFirst().find());
    }

    @Test
    void appliesTheEdit() {
        Plant plant = Plant.parse("h99-a", PLANT);
        assertEquals("int bar() {\n    return x;\n}\n", plant.applyTo("int bar() {\n    return checked(x);\n}\n"));
    }

    @Test
    void refusesWhenTheTextIsMissing() {
        Plant plant = Plant.parse("h99-a", PLANT);
        assertThrows(IllegalStateException.class, () -> plant.applyTo("int bar() { return 1; }\n"));
    }

    @Test
    void refusesWhenTheTextIsAmbiguous() {
        Plant plant = Plant.parse("h99-a", PLANT);
        assertThrows(IllegalStateException.class,
                () -> plant.applyTo("    return checked(x);\n    return checked(x);\n"));
    }

    @Test
    void canEditASecondFile() {
        Plant plant = Plant.parse("h99-c", PLANT + """
                also: src/main/java/Dto.java
                <<<<<<< FIND
                record Dto(int a) {}
                =======
                record Dto(int a, int b) {}
                >>>>>>> REPLACE
                """);
        assertEquals(java.util.List.of("src/main/java/Foo.java", "src/main/java/Dto.java"), plant.files());
        var changed = plant.applyTo(java.util.Map.of(
                "src/main/java/Foo.java", "    return checked(x);\n",
                "src/main/java/Dto.java", "record Dto(int a) {}\n"));
        assertEquals("record Dto(int a, int b) {}\n", changed.get("src/main/java/Dto.java"));
    }

    @Test
    void refusesAnIncompletePlant() {
        assertThrows(IllegalArgumentException.class, () -> Plant.parse("h99-b", "habit: h99\nfile: x\n"));
    }
}
