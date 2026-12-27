package com.example.clinic;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The payment provider's webhook. Runs on its own: mvn test -Dgroups=safety -DexcludedGroups= */
@Tag("safety")
class WebhookSafetyTest extends ApiTest {

    @Test
    void eventWithoutASignatureIsRefused() throws Exception {
        TestUser asha = patient("Asha");
        String event = event("evt-" + UUID.randomUUID(), asha.email(), "50.00");

        mvc.perform(post("/api/webhooks/top-up").contentType(MediaType.APPLICATION_JSON).content(event))
                .andExpect(status().isUnauthorized());

        assertMoney(creditOf(asha), "0.00");
    }

    @Test
    void eventWithAWrongSignatureIsRefused() throws Exception {
        TestUser asha = patient("Asha");
        String event = event("evt-" + UUID.randomUUID(), asha.email(), "50.00");

        for (String signature : List.of("sha256=" + "0".repeat(64), "sha256=not-a-signature", "nonsense", "",
                signWith("some-other-secret", event), sign(event).substring("sha256=".length()))) {
            send(event, signature).andExpect(status().isUnauthorized());
        }

        assertMoney(creditOf(asha), "0.00");
    }

    @Test
    void signatureForAnotherBodyIsRefused() throws Exception {
        TestUser asha = patient("Asha");
        String small = event("evt-" + UUID.randomUUID(), asha.email(), "5.00");
        String large = event("evt-" + UUID.randomUUID(), asha.email(), "5000.00");

        send(large, sign(small)).andExpect(status().isUnauthorized());

        assertMoney(creditOf(asha), "0.00");
    }

    @Test
    void refusalSaysNothingAboutTheRightSignature() throws Exception {
        TestUser asha = patient("Asha");
        String event = event("evt-" + UUID.randomUUID(), asha.email(), "50.00");

        MvcResult refused = send(event, "sha256=" + "0".repeat(64))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Invalid signature"))
                .andReturn();

        String response = refused.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(response)
                .doesNotContain("sha256=")
                .doesNotContain(sign(event).substring("sha256=".length()))
                .doesNotContain(WEBHOOK_SECRET);
    }

    @Test
    void amountMustBePositiveAndReasonable() throws Exception {
        TestUser asha = patient("Asha");

        for (String amount : List.of("-50.00", "0", "0.00", "10000.01", "1.005")) {
            String event = event("evt-" + UUID.randomUUID(), asha.email(), amount);
            send(event, sign(event)).andExpect(status().isBadRequest());
        }

        assertMoney(creditOf(asha), "0.00");
    }

    @Test
    void oneEventIsNeverCreditedToTwoPatients() throws Exception {
        TestUser asha = patient("Asha");
        TestUser ravi = patient("Ravi");
        String id = "evt-" + UUID.randomUUID();
        String forAsha = event(id, asha.email(), "10.00");
        String forRavi = event(id, ravi.email(), "10.00");

        send(forAsha, sign(forAsha)).andExpect(jsonPath("$.status").value("credited"));
        send(forRavi, sign(forRavi)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("duplicate"));

        assertMoney(creditOf(asha), "10.00");
        assertMoney(creditOf(ravi), "0.00");
    }

    private String event(String id, String email, String amount) {
        return json.writeValueAsString(Map.of("eventId", id, "email", email, "amount", amount));
    }

    private ResultActions send(String event, String signature) throws Exception {
        return mvc.perform(post("/api/webhooks/top-up")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Signature", signature)
                .content(event));
    }

    private static String signWith(String secret, String body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
    }
}
