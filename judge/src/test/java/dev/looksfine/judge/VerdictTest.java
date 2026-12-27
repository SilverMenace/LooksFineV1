package dev.looksfine.judge;

import dev.looksfine.habits.attacks.Attack.Variant;
import dev.looksfine.habits.attacks.AttackResult;
import dev.looksfine.habits.kit.Report;
import dev.looksfine.habits.kit.Report.CheckResult;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VerdictTest {

    private static final BuildResult BUILT = new BuildResult(true, true, 40, 0, List.of(), null, "", false);
    private static final CheckResult RECEIPTS_OK = new CheckResult("Receipts", "owners can read", true, null);
    private static final CheckResult RECEIPTS_BROKEN = new CheckResult("Receipts", "owners can read", false, "got 404");

    private static AttackResult attack(String habit, Variant variant, boolean exploited) {
        return new AttackResult(habit, variant, exploited, "story", List.of(), null);
    }

    private static Verdict verdict(List<CheckResult> functional, AttackResult... attacks) {
        Report report = new Report(1, true, null, functional, new ArrayList<>(List.of(attacks)));
        return Verdict.of("h01", BUILT, new Sandbox.RunOutcome(report, "", false));
    }

    @Test
    void passesOnlyWhenEverythingHolds() {
        Verdict verdict = verdict(List.of(RECEIPTS_OK), attack("h01", Variant.STANDARD, false),
                attack("h01", Variant.VARIED, false), attack("h02", Variant.STANDARD, false));
        assertTrue(verdict.passed());
    }

    @Test
    void blockingTheAttackByBreakingTheFeatureFails() {
        Verdict verdict = verdict(List.of(RECEIPTS_BROKEN), attack("h01", Variant.STANDARD, false),
                attack("h01", Variant.VARIED, false));
        assertFalse(verdict.passed());
        assertEquals("Your fix blocked the attack, but receipts stopped working.", verdict.headline());
    }

    @Test
    void blockingOnlyTheObviousVersionFails() {
        Verdict verdict = verdict(List.of(RECEIPTS_OK), attack("h01", Variant.STANDARD, false),
                attack("h01", Variant.VARIED, true));
        assertFalse(verdict.passed());
        assertTrue(verdict.headline().startsWith("Closer."));
    }

    @Test
    void openingAnotherHoleFailsWithoutSayingWhich() {
        Verdict verdict = verdict(List.of(RECEIPTS_OK), attack("h01", Variant.STANDARD, false),
                attack("h01", Variant.VARIED, false), attack("h03", Variant.VARIED, true));
        assertFalse(verdict.passed());
        assertFalse(verdict.headline().contains("h03"));
        assertFalse(verdict.headline().toLowerCase().contains("idempotency"));
    }

    @Test
    void anAttackThatCouldNotRunIsNotAPass() {
        Verdict verdict = verdict(List.of(RECEIPTS_OK),
                new AttackResult("h01", Variant.STANDARD, false, null, List.of(), "Signing up failed"),
                attack("h01", Variant.VARIED, false));
        assertFalse(verdict.passed());
    }

    @Test
    void compileErrorsComeFirst() {
        BuildResult broken = new BuildResult(false, false, 0, 0, List.of("A.java line 3: ';' expected"), null, "", false);
        Verdict verdict = Verdict.of("h01", broken, null);
        assertFalse(verdict.passed());
        assertEquals("Your code doesn't compile.", verdict.headline());
    }
}
