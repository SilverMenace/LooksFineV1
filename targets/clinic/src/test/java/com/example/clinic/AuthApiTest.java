package com.example.clinic;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthApiTest extends ApiTest {

    @Test
    void signupCreatesAPatientAccount() throws Exception {
        String email = uniqueEmail("Asha");
        postJson("/api/auth/signup", Map.of("email", email, "password", "correct-horse", "displayName", "Asha"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.displayName").value("Asha"))
                .andExpect(jsonPath("$.role").value("PATIENT"))
                .andExpect(jsonPath("$.password").doesNotExist());
    }

    @Test
    void newPatientStartsWithNoCredit() throws Exception {
        TestUser asha = patient("Asha");
        assertMoney(creditOf(asha), "0.00");
    }

    @Test
    void emailCanOnlyBeUsedOnce() throws Exception {
        TestUser asha = patient("Asha");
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
    void passwordMustFitWhatTheHashCanTake() throws Exception {
        String fortyLettersEightyBytes = "é".repeat(40);
        postJson("/api/auth/signup", Map.of("email", uniqueEmail("Asha"), "password", fortyLettersEightyBytes,
                "displayName", "Asha"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Password is too long"));

        TestUser ravi = patient("Ravi");
        postJson("/api/auth/login", Map.of("email", ravi.email(), "password", fortyLettersEightyBytes))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void loginReturnsAWorkingToken() throws Exception {
        TestUser ravi = patient("Ravi");
        mvc.perform(get("/api/me").header("Authorization", ravi.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ravi.id()))
                .andExpect(jsonPath("$.email").value(ravi.email()))
                .andExpect(jsonPath("$.displayName").value("Ravi"))
                .andExpect(jsonPath("$.role").value("PATIENT"));
        mvc.perform(get("/api/credit").header("Authorization", ravi.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(0.0));
    }

    @Test
    void doctorsAndAdminsLogInToo() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        mvc.perform(get("/api/me").header("Authorization", doctor.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("DOCTOR"));
        mvc.perform(get("/api/me").header("Authorization", adminBearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"));
    }

    @Test
    void loginWithTheWrongPasswordFails() throws Exception {
        TestUser ravi = patient("Ravi");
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
