package com.example.clinic.topup;

import com.example.clinic.ClinicProperties;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** The signature check on its own, without a database. Runs with the other safety tests. */
@Tag("safety")
class WebhookSignatureTest {

    private static final ClinicProperties PROPERTIES = new ClinicProperties(
            "a-jwt-secret-that-is-long-enough-for-tests", Duration.ofHours(1), "test-webhook-secret",
            "https://clinic.example.test/reset", null);

    private final WebhookSignature signature = new WebhookSignature(PROPERTIES);
    private final byte[] body = "{\"eventId\":\"evt-1\",\"amount\":\"10.00\"}".getBytes(StandardCharsets.UTF_8);

    @Test
    void acceptsTheSignatureOfTheSameBody() {
        assertThat(signature.matches(body, signature.expectedHeader(body))).isTrue();
    }

    @Test
    void ignoresCaseAndSurroundingSpaces() {
        String header = " " + signature.expectedHeader(body).toUpperCase() + " ";
        assertThat(signature.matches(body, header)).isTrue();
    }

    @Test
    void rejectsAMissingOrEmptyHeader() {
        assertThat(signature.matches(body, null)).isFalse();
        assertThat(signature.matches(body, "")).isFalse();
        assertThat(signature.matches(body, "   ")).isFalse();
    }

    @Test
    void rejectsTheSignatureOfAnotherBody() {
        byte[] other = "{\"eventId\":\"evt-1\",\"amount\":\"9999.00\"}".getBytes(StandardCharsets.UTF_8);
        assertThat(signature.matches(other, signature.expectedHeader(body))).isFalse();
    }

    @Test
    void rejectsASignatureMadeWithAnotherSecret() {
        ClinicProperties others = new ClinicProperties(PROPERTIES.jwtSecret(), PROPERTIES.tokenLifetime(),
                "some-other-webhook-secret", PROPERTIES.resetLinkBase(), null);
        String forged = new WebhookSignature(others).expectedHeader(body);
        assertThat(signature.matches(body, forged)).isFalse();
    }

    @Test
    void rejectsTheRightDigestWithoutItsPrefixOrCutShort() {
        String expected = signature.expectedHeader(body);
        assertThat(signature.matches(body, expected.substring("sha256=".length()))).isFalse();
        assertThat(signature.matches(body, expected.substring(0, expected.length() - 1))).isFalse();
        assertThat(signature.matches(body, expected + "0")).isFalse();
    }
}
