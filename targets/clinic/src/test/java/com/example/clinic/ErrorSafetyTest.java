package com.example.clinic;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What error responses say. Runs on its own: mvn test -Dgroups=safety -DexcludedGroups= */
@Tag("safety")
class ErrorSafetyTest extends ApiTest {

    @Test
    void unreadableRequestsGetAPlainError() throws Exception {
        String response = mvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": "))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(response)
                .doesNotContain("Exception")
                .doesNotContain("com.example")
                .doesNotContain("org.springframework")
                .doesNotContain("tools.jackson")
                .doesNotContain("stackTrace");
    }

    @Test
    void wrongKindsOfValuesGetAPlainError() throws Exception {
        TestUser asha = patient("Asha");
        mvc.perform(get("/api/appointments/not-a-number").header("Authorization", asha.bearer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Invalid value for id"));
    }

    @Test
    void loginFailuresDoNotSayWhichPartWasWrong() throws Exception {
        TestUser asha = patient("Asha");

        String wrongPassword = body(postJson("/api/auth/login", Map.of("email", asha.email(), "password", "wrong-password"))
                .andExpect(status().isUnauthorized())).get("detail").asString();
        String unknownEmail = body(postJson("/api/auth/login", Map.of("email", uniqueEmail("nobody"), "password", "wrong-password"))
                .andExpect(status().isUnauthorized())).get("detail").asString();

        assertThat(wrongPassword).isEqualTo(unknownEmail);
        assertThat(wrongPassword).doesNotContain(asha.email());
    }

    @Test
    void closedAccountsGetTheSameLoginError() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        mvc.perform(post("/api/admin/doctors/{id}/deactivate", doctor.id()).header("Authorization", adminBearer()))
                .andExpect(status().isNoContent());

        String closed = body(postJson("/api/auth/login", Map.of("email", doctor.email(), "password", doctor.password()))
                .andExpect(status().isUnauthorized())).get("detail").asString();
        String unknown = body(postJson("/api/auth/login", Map.of("email", uniqueEmail("nobody"), "password", "wrong-password"))
                .andExpect(status().isUnauthorized())).get("detail").asString();

        assertThat(closed).isEqualTo(unknown);
    }
}
