package com.example.clinic;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PasswordResetApiTest extends ApiTest {

    private static final Pattern TOKEN = Pattern.compile("token=([A-Za-z0-9_-]+)");

    @Test
    void resetLinkLetsTheOwnerChooseANewPassword() throws Exception {
        TestUser asha = patient("Asha");
        postJson("/api/auth/password-reset", Map.of("email", asha.email())).andExpect(status().isAccepted());

        String token = latestResetToken(asha.email());
        postJson("/api/auth/password-reset/confirm", Map.of("token", token, "newPassword", "brand-new-password"))
                .andExpect(status().isNoContent());

        login(asha.email(), "brand-new-password");
        postJson("/api/auth/login", Map.of("email", asha.email(), "password", asha.password()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void resettingThePasswordSignsOutOldSessions() throws Exception {
        TestUser asha = patient("Asha");
        mvc.perform(get("/api/me").header("Authorization", asha.bearer())).andExpect(status().isOk());

        postJson("/api/auth/password-reset", Map.of("email", asha.email())).andExpect(status().isAccepted());
        postJson("/api/auth/password-reset/confirm",
                Map.of("token", latestResetToken(asha.email()), "newPassword", "brand-new-password"))
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/me").header("Authorization", asha.bearer())).andExpect(status().isUnauthorized());
        String fresh = login(asha.email(), "brand-new-password");
        mvc.perform(get("/api/me").header("Authorization", "Bearer " + fresh)).andExpect(status().isOk());
    }

    @Test
    void doctorsCanResetTheirPasswordToo() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        postJson("/api/auth/password-reset", Map.of("email", doctor.email())).andExpect(status().isAccepted());
        postJson("/api/auth/password-reset/confirm",
                Map.of("token", latestResetToken(doctor.email()), "newPassword", "brand-new-password"))
                .andExpect(status().isNoContent());
        login(doctor.email(), "brand-new-password");
    }

    @Test
    void unknownEmailLooksTheSameAndSendsNothing() throws Exception {
        String email = uniqueEmail("ghost");
        postJson("/api/auth/password-reset", Map.of("email", email)).andExpect(status().isAccepted());
        assertThat(emailsTo(email)).isEmpty();
    }

    @Test
    void madeUpTokenIsRejected() throws Exception {
        postJson("/api/auth/password-reset/confirm", Map.of("token", "made-up-token", "newPassword", "brand-new-password"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void newPasswordMustBeLongEnough() throws Exception {
        TestUser asha = patient("Asha");
        postJson("/api/auth/password-reset", Map.of("email", asha.email())).andExpect(status().isAccepted());
        postJson("/api/auth/password-reset/confirm",
                Map.of("token", latestResetToken(asha.email()), "newPassword", "short"))
                .andExpect(status().isBadRequest());
    }

    private List<String> emailsTo(String email) {
        return jdbc.queryForList("select body from outbox_emails where recipient = ? order by id desc", String.class, email);
    }

    private String latestResetToken(String email) {
        List<String> bodies = emailsTo(email);
        assertThat(bodies).isNotEmpty();
        Matcher matcher = TOKEN.matcher(bodies.getFirst());
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }
}
