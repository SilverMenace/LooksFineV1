package dev.looksfine.judge;

import dev.looksfine.habits.source.SourceTree;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceTreeTest {

    @TempDir
    Path temp;

    private Path project(String name) throws Exception {
        Path project = temp.resolve(name);
        Path pkg = project.resolve("src/main/java/demo");
        Files.createDirectories(pkg);
        Files.writeString(pkg.resolve("A.java"), "class A {}");
        Files.writeString(pkg.resolve("B.java"), "class B {}");
        return project;
    }

    @Test
    void acceptsChangesToExistingFiles() throws Exception {
        SourceTree original = SourceTree.load(project("original"));
        Path player = project("player");
        Files.writeString(player.resolve("src/main/java/demo/A.java"), "class A { int fixed; }");
        SourceTree.Submission submission = SourceTree.submission(player, original);
        assertTrue(submission.valid(), submission.problems().toString());
        assertTrue(submission.tree().changedFrom(original).contains("src/main/java/demo/A.java"));
    }

    @Test
    void rejectsNewFiles() throws Exception {
        SourceTree original = SourceTree.load(project("original"));
        Path player = project("player");
        Files.writeString(player.resolve("src/main/java/demo/Sneaky.java"), "class Sneaky {}");
        assertFalse(SourceTree.submission(player, original).valid());
    }

    @Test
    void rejectsDeletedFiles() throws Exception {
        SourceTree original = SourceTree.load(project("original"));
        Path player = project("player");
        Files.delete(player.resolve("src/main/java/demo/B.java"));
        assertFalse(SourceTree.submission(player, original).valid());
    }

    @Test
    void rejectsFilesThatAreNotJava() throws Exception {
        SourceTree original = SourceTree.load(project("original"));
        Path player = project("player");
        Files.writeString(player.resolve("src/main/java/demo/application.yml"), "x: 1");
        assertFalse(SourceTree.submission(player, original).valid());
    }

    @Test
    void rejectsLinks() throws Exception {
        SourceTree original = SourceTree.load(project("original"));
        Path player = project("player");
        Path b = player.resolve("src/main/java/demo/B.java");
        Files.delete(b);
        Files.createSymbolicLink(b, Path.of("/etc/passwd"));
        assertFalse(SourceTree.submission(player, original).valid());
    }
}
