package dev.looksfine.judge;

import dev.looksfine.habits.source.LineDiff;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LineDiffTest {

    @Test
    void countsAddedAndRemovedLines() {
        assertEquals(0, LineDiff.changedLines("a\nb\nc\n", "a\nb\nc\n"));
        assertEquals(1, LineDiff.changedLines("a\nb\nc\n", "a\nc\n"));
        assertEquals(2, LineDiff.changedLines("a\nb\nc\n", "a\nB\nc\n"));
    }

    @Test
    void rendersRemovedBeforeAdded() {
        String rendered = LineDiff.render("a\nb\nc\n", "a\nB\nc\n", 1);
        assertTrue(rendered.indexOf("- b") < rendered.indexOf("+ B"), rendered);
    }
}
