package dev.looksfine.platform.auth;

/** The logged-in player for the current request. */
public record Player(long id, String name) {
}
