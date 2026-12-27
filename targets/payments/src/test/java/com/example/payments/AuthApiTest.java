package com.example.payments;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthApiTest extends ApiTest {

    @Test
    void signupCreatesAPersonalAccount() throws Exception {
        String email = uniqueEmail("Asha");
        postJson("/api/auth/signup", Map.of("email", email, "password", "correct-horse", "displayName", "Asha"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.displayName").value("Asha"))
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.password").doesNotExist());
    }

    @Test
    void signupCanCreateAMerchantAccount() throws Exception {
        postJson("/api/auth/signup", Map.of("email", uniqueEmail("Shop"), "password", "correct-horse",
                "displayName", "Corner Shop", "accountType", "MERCHANT"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("MERCHANT"));
    }

    @Test
    void emailCanOnlyBeUsedOnce() throws Exception {
        TestUser asha = signup("Asha");
        postJson("/api/auth/signup", Map.of("email", asha.email().toUpperCase(), "password", "another-password",
                "displayName", "Someone"))
                .andExpect(status().isConflict());
    }

    @Test
    void signupRejectsInvalidInput() throws Exception {
        postJson("/api/auth/signup", Map.of("email", "not-an-email", "password", "short", "displayName", ""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.password").exists())
                .andExpect(jsonPath("$.errors.displayName").exists());
    }

    @Test
    void loginReturnsAWorkingToken() throws Exception {
        TestUser ravi = signup("Ravi");
        mvc.perform(get("/api/me").header("Authorization", ravi.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ravi.id()))
                .andExpect(jsonPath("$.email").value(ravi.email()))
                .andExpect(jsonPath("$.displayName").value("Ravi"))
                .andExpect(jsonPath("$.role").value("USER"));
        mvc.perform(get("/api/wallet").header("Authorization", ravi.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(0.0));
    }

    @Test
    void loginWithTheWrongPasswordFails() throws Exception {
        TestUser ravi = signup("Ravi");
        postJson("/api/auth/login", Map.of("email", ravi.email(), "password", "wrong-password"))
                .andExpect(status().isUnauthorized());
        postJson("/api/auth/login", Map.of("email", uniqueEmail("nobody"), "password", "whatever"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void profileNeedsAToken() throws Exception {
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me").header("Authorization", "Bearer not.a.token"))
                .andExpect(status().isUnauthorized());
    }
}
