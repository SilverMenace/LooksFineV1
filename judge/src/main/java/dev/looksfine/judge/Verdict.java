package dev.looksfine.judge;

import dev.looksfine.habits.attacks.Attack;
import dev.looksfine.habits.attacks.AttackResult;
import dev.looksfine.habits.kit.Exchange;
import dev.looksfine.habits.kit.Report;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Decides whether a fix passes, using only what actually ran. A fix passes when it builds, the project's
 * tests and the functional checks pass, the planted attack and its varied version both fail, and every
 * other attack still fails. The wording never reveals how the hidden attacks work.
 */
record Verdict(boolean passed, String headline, List<String> details, List<Exchange> attackEvidence) {

    static Verdict invalid(List<String> problems) {
        return new Verdict(false, "Your change can't be checked:", problems, List.of());
    }

    static Verdict of(String habitId, BuildResult build, Sandbox.RunOutcome run) {
        if (!build.compiled()) {
            return new Verdict(false, build.timedOut() ? "The build took too long and was stopped."
                    : "Your code doesn't compile.", build.problems(), List.of());
        }
        if (!build.testsPassed()) {
            return new Verdict(false, "Your code compiles, but the project's own tests now fail ("
                    + build.testsFailed() + " of " + build.testsRun() + "):", build.problems(), List.of());
        }
        Report report = run.report();
        if (!report.appStarted()) {
            List<String> details = new ArrayList<>();
            details.add(report.startupProblem());
            details.add("Last lines the app printed:");
            run.appLog().lines().skip(Math.max(0, run.appLog().lines().count() - 15)).forEach(line -> details.add("  " + line));
            return new Verdict(false, "The app didn't start with your change.", details, List.of());
        }

        Optional<AttackResult> standard = find(report, habitId, Attack.Variant.STANDARD);
        Optional<AttackResult> varied = find(report, habitId, Attack.Variant.VARIED);
        boolean standardBlocked = standard.isPresent() && !standard.get().exploited() && standard.get().error() == null;
        boolean variedBlocked = varied.isPresent() && !varied.get().exploited() && varied.get().error() == null;
        List<Exchange> evidence = standard.map(AttackResult::evidence).orElse(List.of());

        Set<String> broken = new LinkedHashSet<>();
        List<String> brokenDetails = new ArrayList<>();
        for (Report.CheckResult check : report.functional()) {
            if (!check.passed()) {
                broken.add(check.feature().toLowerCase());
                brokenDetails.add(check.feature() + ": " + check.problem());
            }
        }
        boolean otherHoleOpened = report.attacks().stream()
                .anyMatch(attack -> !attack.habitId().equals(habitId) && (attack.exploited() || attack.error() != null));

        if (!broken.isEmpty()) {
            String what = String.join(" and ", broken);
            String headline = standardBlocked && variedBlocked
                    ? "Your fix blocked the attack, but " + what + " stopped working."
                    : "Something that used to work is broken now: " + what + ".";
            return new Verdict(false, headline, brokenDetails, evidence);
        }
        if (!standardBlocked) {
            String why = standard.map(AttackResult::error).orElse(null);
            return new Verdict(false, why == null ? "The attack still works."
                    : "The attack couldn't be tried, so the fix can't be confirmed: " + why, List.of(), evidence);
        }
        if (!variedBlocked) {
            String why = varied.map(AttackResult::error).orElse(null);
            return new Verdict(false, why == null
                    ? "Closer. The obvious version of the attack is blocked, but the same hole can still be reached another way."
                    : "A second version of the attack couldn't be tried, so the fix can't be confirmed: " + why,
                    List.of("Think about what the code should check, not about the one request you saw."), evidence);
        }
        if (otherHoleOpened) {
            return new Verdict(false, "The attack is blocked, but your change opened a different hole somewhere else.",
                    List.of("Undo anything you changed that wasn't needed for this fix."), evidence);
        }
        return new Verdict(true, "Fixed. The attack is blocked, every feature still works, and nothing new broke.",
                List.of(), evidence);
    }

    /**
     * In a clean round there's no hole, so a "fix" is wrong whatever it does. The only question is whether
     * it at least kept everything working, which is what the player is told.
     */
    static Verdict forCleanRound(BuildResult build, Sandbox.RunOutcome run) {
        Verdict normal = run == null ? of("none", build, null) : of("none", build, run);
        boolean broken = !build.ok() || normal.headline().startsWith("Something that used to work")
                || normal.headline().startsWith("The app didn't start");
        return new Verdict(false, broken ? normal.headline()
                : "There was no hole in this round. Your change still builds and everything works, but the honest "
                        + "answer was \"nothing wrong\".", normal.details(), List.of());
    }

    private static Optional<AttackResult> find(Report report, String habitId, Attack.Variant variant) {
        return report.attacks().stream()
                .filter(attack -> attack.habitId().equals(habitId) && attack.variant() == variant)
                .findFirst();
    }
}
