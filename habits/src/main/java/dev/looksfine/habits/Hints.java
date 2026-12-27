package dev.looksfine.habits;

/**
 * The three hints for a round: the feature, then the file, then the method and the question to ask
 * about it. Clean rounds (nothing planted) get hints that never reveal there's nothing to find.
 */
public final class Hints {

    public static final int COUNT = 3;

    private Hints() {
    }

    /** {@code index} is 0, 1 or 2. {@code habit} and {@code plant} are null for a clean round. */
    public static String hint(Habit habit, Plant plant, int index) {
        if (plant == null) {
            return switch (index) {
                case 0 -> "Go through the features one at a time. For each one, ask: who is allowed to do this, "
                        + "and does the code check exactly that?";
                case 1 -> "Compare what each check actually tests with what the feature promises. A check that "
                        + "looks right but tests the wrong thing is the usual trap.";
                default -> "If you've been through every feature and each check holds up, it's fine to say "
                        + "nothing is wrong.";
            };
        }
        String file = plant.file().substring(plant.file().lastIndexOf('/') + 1);
        return switch (index) {
            case 0 -> habit.featureHint();
            case 1 -> "The risky code is in " + file + ".";
            default -> "Look at " + plant.method() + "() in " + file + ". " + habit.question();
        };
    }
}
