package dev.looksfine.habits.kit;

/** A user the checker created for this run, logged in and ready to act. */
public record Person(String name, String email, String password, long userId, String token, boolean merchant) {

    public Person withToken(String newToken) {
        return new Person(name, email, password, userId, newToken, merchant);
    }
}
