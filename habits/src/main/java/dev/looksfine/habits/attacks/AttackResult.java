package dev.looksfine.habits.attacks;

import dev.looksfine.habits.kit.Exchange;

import java.util.List;

/**
 * What happened when an attack ran.
 *
 * @param exploited true if the attack did real damage (checked against the database or the leaked data)
 * @param story     one plain sentence about what happened, for the player
 * @param evidence  the requests that matter, for the attack replay
 * @param error     set when the attack couldn't run at all (setup broke), which proves nothing either way
 */
public record AttackResult(String habitId, Attack.Variant variant, boolean exploited, String story,
        List<Exchange> evidence, String error) {

    public static AttackResult exploited(String habitId, Attack.Variant variant, String story, List<Exchange> evidence) {
        return new AttackResult(habitId, variant, true, story, evidence, null);
    }

    public static AttackResult blocked(String habitId, Attack.Variant variant, String story, List<Exchange> evidence) {
        return new AttackResult(habitId, variant, false, story, evidence, null);
    }

    public static AttackResult couldNotRun(String habitId, Attack.Variant variant, String error) {
        return new AttackResult(habitId, variant, false, null, List.of(), error);
    }
}
