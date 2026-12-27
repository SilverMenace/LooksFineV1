package dev.looksfine.habits.attacks;

import dev.looksfine.habits.kit.World;

/**
 * Tries to exploit one habit in one sample app. Must be harmless on a safe app: there it simply fails.
 * The VARIED version reaches the same hole a different way, so a fix can't just block one request.
 */
public interface Attack<W extends World> {

    enum Variant { STANDARD, VARIED }

    String habitId();

    AttackResult run(W world, Variant variant);
}
