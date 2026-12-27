package dev.looksfine.habits.kit;

/** A normal step (sign up, top up, pay) failed, so a check or attack could not even get started. */
public class SetupFailed extends RuntimeException {

    public SetupFailed(String step, Api.Response response) {
        super(step + " failed (HTTP " + response.status() + ")");
    }

    public SetupFailed(String message) {
        super(message);
    }
}
