package dev.looksfine.judge;

import dev.looksfine.habits.Scoring;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScoringTest {

    private final Scoring scoring = new Scoring();

    @Test
    void fastCleanGuidedFix() {
        Scoring.Score score = scoring.fixed("easy", false, true, 0, Duration.ofMinutes(3), 0);
        assertEquals(100 + 50 + 50, score.points(), score.breakdown().toString());
    }

    @Test
    void huntIsWorthMoreAndHintsCost() {
        Scoring.Score guided = scoring.fixed("hard", false, false, 0, Duration.ofMinutes(40), 0);
        Scoring.Score hunt = scoring.fixed("hard", true, false, 0, Duration.ofMinutes(40), 0);
        Scoring.Score hinted = scoring.fixed("hard", true, false, 3, Duration.ofMinutes(40), 0);
        assertEquals(200, guided.points());
        assertEquals(300, hunt.points());
        assertEquals(300 - 10 - 20 - 40, hinted.points());
    }

    @Test
    void timeBonusShrinksToNothing() {
        assertEquals(50, scoring.fixed("easy", false, false, 0, Duration.ofMinutes(5), 0).points() - 100);
        int halfway = scoring.fixed("easy", false, false, 0, Duration.ofSeconds((long) (17.5 * 60)), 0).points() - 100;
        assertEquals(25, halfway);
        assertEquals(100, scoring.fixed("easy", false, false, 0, Duration.ofMinutes(31), 0).points());
    }

    @Test
    void falseClaimsCostPoints() {
        assertTrue(scoring.cleanFalseClaim().points() < 0);
        assertEquals(-30, scoring.revealed(1).points());
        assertEquals(100 - 60, scoring.fixed("easy", false, false, 0, Duration.ofMinutes(40), 2).points());
    }
}
