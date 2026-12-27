package com.example.payments;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TopUpApiTest extends ApiTest {

    @Test
    void signedTopUpCreditsTheWallet() throws Exception {
        TestUser ravi = signup("Ravi");
        String event = event("evt-" + UUID.randomUUID(), ravi.email(), "75.25");

        send(event)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("credited"));
        assertMoney(balanceOf(ravi), "75.25");
    }

    @Test
    void repeatedEventIsOnlyCreditedOnce() throws Exception {
        TestUser ravi = signup("Ravi");
        String event = event("evt-" + UUID.randomUUID(), ravi.email(), "10.00");

        send(event).andExpect(jsonPath("$.status").value("credited"));
        send(event).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("duplicate"));
        assertMoney(balanceOf(ravi), "10.00");
    }

    @Test
    void topUpForAnUnknownEmailIsRejected() throws Exception {
        send(event("evt-" + UUID.randomUUID(), uniqueEmail("nobody"), "10.00"))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void malformedEventIsRejected() throws Exception {
        send("{\"eventId\": \"evt-1\"").andExpect(status().isBadRequest());
    }

    private String event(String id, String email, String amount) {
        return json.writeValueAsString(Map.of("eventId", id, "email", email, "amount", amount));
    }

    private org.springframework.test.web.servlet.ResultActions send(String event) throws Exception {
        return mvc.perform(post("/api/webhooks/top-up")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Signature", sign(event))
                .content(event));
    }
}
