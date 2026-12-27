package dev.looksfine.habits.kit;

/** A functional check found the app not doing its job. The message is shown to the player. */
public class CheckFailed extends RuntimeException {

    public CheckFailed(String message) {
        super(message);
    }
}
