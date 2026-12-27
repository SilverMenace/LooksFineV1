package com.example.clinic.security;

import com.example.clinic.user.User;
import com.example.clinic.user.UserRepository;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Optional;

/**
 * Rejects tokens issued before the user's last password change, tokens for closed accounts,
 * and tokens for users that no longer exist.
 */
class CurrentSessionValidator implements OAuth2TokenValidator<Jwt> {

    static final String SESSION_VERSION = "sv";

    private static final OAuth2Error STALE = new OAuth2Error("invalid_token", "Session is no longer valid", null);

    private final UserRepository users;

    CurrentSessionValidator(UserRepository users) {
        this.users = users;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        Object version = jwt.getClaim(SESSION_VERSION);
        Optional<User> user;
        try {
            user = users.findById(Long.valueOf(jwt.getSubject()));
        } catch (NumberFormatException e) {
            return OAuth2TokenValidatorResult.failure(STALE);
        }
        boolean current = version instanceof Number number
                && user.map(u -> u.isActive() && u.getSessionVersion() == number.intValue()).orElse(false);
        return current ? OAuth2TokenValidatorResult.success() : OAuth2TokenValidatorResult.failure(STALE);
    }
}
