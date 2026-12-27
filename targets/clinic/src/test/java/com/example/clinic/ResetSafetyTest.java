package com.example.clinic;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Password reset links. Runs on its own: mvn test -Dgroups=safety -DexcludedGroups= */
@Tag("safety")
class ResetSafetyTest extends ApiTest {

    private static final Pattern TOKEN = Pattern.compile("token=([A-Za-z0-9_-]+)");

    @Test
    void resetLinkWorksOnlyOnce() throws Exception {
        TestUser asha = patient("Asha");
        String token = requestLink(asha);

        confirm(token, "first-new-password").andExpect(status().isNoContent());
        confirm(token, "second-new-password").andExpect(status().isBadRequest());

        login(asha.email(), "first-new-password");
        postJson("/api/auth/login", Map.of("email", asha.email(), "password", "second-new-password"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void askingForANewLinkRetiresTheOldOne() throws Exception {
        TestUser asha = patient("Asha");
        String older = requestLink(asha);
        String newer = requestLink(asha);
        assertThat(newer).isNotEqualTo(older);

        confirm(older, "brand-new-password").andExpect(status().isBadRequest());
        confirm(newer, "brand-new-password").andExpect(status().isNoContent());
    }

    @Test
    void usingALinkRetiresEveryOtherOpenLink() throws Exception {
        TestUser asha = patient("Asha");
        String token = requestLink(asha);
        String another = "another-link-" + UUID.randomUUID();
        jdbc.update("insert into password_reset_tokens (user_id, token_hash, expires_at) "
                + "values (?, ?, now() + interval '30 minutes')", asha.id(), sha256(another));

        confirm(token, "first-new-password").andExpect(status().isNoContent());

        confirm(another, "second-new-password").andExpect(status().isBadRequest());
        login(asha.email(), "first-new-password");
    }

    @Test
    void expiredLinkIsRefused() throws Exception {
        TestUser asha = patient("Asha");
        String token = requestLink(asha);
        jdbc.update("update password_reset_tokens set expires_at = now() - interval '1 minute' where user_id = ?",
                asha.id());

        confirm(token, "brand-new-password").andExpect(status().isBadRequest());

        login(asha.email(), asha.password());
    }

    private String requestLink(TestUser user) throws Exception {
        postJson("/api/auth/password-reset", Map.of("email", user.email())).andExpect(status().isAccepted());
        List<String> bodies = jdbc.queryForList(
                "select body from outbox_emails where recipient = ? order by id desc", String.class, user.email());
        assertThat(bodies).isNotEmpty();
        Matcher matcher = TOKEN.matcher(bodies.getFirst());
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private ResultActions confirm(String token, String newPassword) throws Exception {
        return postJson("/api/auth/password-reset/confirm", Map.of("token", token, "newPassword", newPassword));
    }

    private static String sha256(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    }
}
