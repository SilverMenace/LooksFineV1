package dev.looksfine.habits.kit;

import dev.looksfine.habits.attacks.AttackResult;

import java.util.List;

/** Everything one checker run found. The checker prints it as JSON between the markers; the judge reads it. */
public record Report(long seed, boolean appStarted, String startupProblem, List<CheckResult> functional,
        List<AttackResult> attacks) {

    public static final String BEGIN = "----- LOOKSFINE REPORT BEGIN -----";
    public static final String END = "----- LOOKSFINE REPORT END -----";

    public record CheckResult(String feature, String name, boolean passed, String problem) {
    }
}
