package com.example.clinic.user;

import com.example.clinic.web.ApiException;

import java.nio.charset.StandardCharsets;

/** Rules for passwords that the request annotations can't express, because they count bytes rather than characters. */
final class PasswordRules {

    /** The longest password bcrypt can hash. */
    private static final int MAX_BYTES = 72;

    private PasswordRules() {
    }

    static boolean fits(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES;
    }

    static void requireFits(String password) {
        if (!fits(password)) {
            throw ApiException.badRequest("Password is too long");
        }
    }
}
