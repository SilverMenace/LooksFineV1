package dev.looksfine.judge;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnswerMatchingTest {

    private static final String FILE = "src/main/java/com/example/payments/transfer/TransferService.java";

    @Test
    void fileMatchesHowPeopleTypeIt() {
        assertTrue(Game.sameFile("TransferService.java", FILE));
        assertTrue(Game.sameFile("transferservice", FILE));
        assertTrue(Game.sameFile(" " + FILE + " ", FILE));
        assertFalse(Game.sameFile("RefundService.java", FILE));
    }

    @Test
    void methodMatchesHowPeopleTypeIt() {
        assertTrue(Game.sameMethod("receipt", "receipt"));
        assertTrue(Game.sameMethod("receipt()", "receipt"));
        assertTrue(Game.sameMethod("TransferService.receipt(Long, Long)", "receipt"));
        assertFalse(Game.sameMethod("search", "receipt"));
    }
}
