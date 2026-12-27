package dev.looksfine.platform;

import dev.looksfine.habits.source.PlayerFiles;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContentTest {

    @Test
    void playersSeeTheDefaultTestsButNotTheTaggedOnes() {
        Content content = new Content(new PlatformProperties("../targets", 2, 0.2, 14, null));
        assertTrue(content.apps().stream().anyMatch(app -> app.id().equals("clinic")), "both apps are offered");
        Set<String> shown = content.app("payments").testFiles().keySet();
        assertTrue(shown.contains("src/test/java/com/example/payments/TransferApiTest.java"), shown.toString());
        assertTrue(shown.contains("src/test/java/com/example/payments/ApiTest.java"));
        assertFalse(shown.stream().anyMatch(path -> path.endsWith("LedgerConcurrencyTest.java")),
                "the parallel tests say what each lock is for");
        assertTrue(content.app("payments").testFiles().values().stream().noneMatch(text -> text.contains("@Tag(")));
        Set<String> clinic = content.app("clinic").testFiles().keySet();
        assertTrue(clinic.stream().anyMatch(path -> path.endsWith("BookingApiTest.java")), clinic.toString());
        assertFalse(clinic.stream().anyMatch(path -> path.contains("Safety") || path.contains("Concurrency")),
                "the clinic's safety and parallel tests stay hidden");
    }

    @Test
    void onlyTaggedTestFilesAreHidden() {
        assertTrue(PlayerFiles.hidden("src/test/java/a/SafetyTest.java", "@Tag(\"safety\")\nclass SafetyTest {}"));
        assertFalse(PlayerFiles.hidden("src/test/java/a/ApiTest.java", "class ApiTest {}"));
        assertFalse(PlayerFiles.hidden("src/main/java/a/Tagged.java", "@Tag(\"x\")"), "only tests are filtered");
    }
}
