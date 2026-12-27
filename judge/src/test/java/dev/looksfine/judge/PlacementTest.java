package dev.looksfine.judge;

import dev.looksfine.habits.Plant;
import dev.looksfine.habits.source.Placement;
import dev.looksfine.habits.source.SourceTree;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlacementTest {

    @TempDir
    Path temp;

    @Test
    void aMarkNearThePlantedLinesIsTheRightPlace() throws Exception {
        Path pkg = temp.resolve("src/main/java/demo");
        Files.createDirectories(pkg);
        StringBuilder code = new StringBuilder();
        for (int i = 1; i <= 60; i++) {
            code.append(i == 30 ? "        check(owner);\n" : "        line" + i + "();\n");
        }
        Files.writeString(pkg.resolve("A.java"), code.toString());
        Files.writeString(pkg.resolve("B.java"), "class B {}\n");
        SourceTree original = SourceTree.load(temp);
        Plant plant = Plant.parse("h99-a", """
                habit: h99
                file: src/main/java/demo/A.java
                method: run
                <<<<<<< FIND
                        check(owner);
                =======
                >>>>>>> REPLACE
                """);

        assertTrue(Placement.isRightPlace(original, plant, "src/main/java/demo/A.java", 30));
        assertTrue(Placement.isRightPlace(original, plant, "src/main/java/demo/A.java", 25));
        assertFalse(Placement.isRightPlace(original, plant, "src/main/java/demo/A.java", 5));
        assertFalse(Placement.isRightPlace(original, plant, "src/main/java/demo/B.java", 1));
    }
}
