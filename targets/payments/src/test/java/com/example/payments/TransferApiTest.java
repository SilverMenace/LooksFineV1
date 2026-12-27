package com.example.payments;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TransferApiTest extends ApiTest {

    @Test
    void sendingMoneyMovesItBetweenWallets() throws Exception {
        TestUser ravi = signup("Ravi");
        TestUser asha = signup("Asha");
        topUp(ravi, "100.00");

        JsonNode receipt = pay(ravi, asha, "35.50", "Dinner");

        assertThat(receipt.get("from").get("email").asString()).isEqualTo(ravi.email());
        assertThat(receipt.get("to").get("name").asString()).isEqualTo("Asha");
        assertMoney(receipt.get("amount").decimalValue(), "35.50");
        assertThat(receipt.get("note").asString()).isEqualTo("Dinner");
        assertMoney(balanceOf(ravi), "64.50");
        assertMoney(balanceOf(asha), "35.50");
    }

    @Test
    void bothSidesCanReadTheReceipt() throws Exception {
        TestUser ravi = signup("Ravi");
        TestUser asha = signup("Asha");
        topUp(ravi, "50.00");
        long id = pay(ravi, asha, "12.00", "Books").get("id").asLong();

        for (TestUser party : new TestUser[] {ravi, asha}) {
            mvc.perform(get("/api/transfers/{id}", id).header("Authorization", party.bearer()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(id))
                    .andExpect(jsonPath("$.amount").value(12.0))
                    .andExpect(jsonPath("$.note").value("Books"))
                    .andExpect(jsonPath("$.refunded").value(0.0));
        }
    }

    @Test
    void missingReceiptIsNotFound() throws Exception {
        TestUser ravi = signup("Ravi");
        mvc.perform(get("/api/transfers/{id}", Long.MAX_VALUE).header("Authorization", ravi.bearer()))
                .andExpect(status().isNotFound());
    }

    @Test
    void cannotSendMoreThanTheBalance() throws Exception {
        TestUser ravi = signup("Ravi");
        TestUser asha = signup("Asha");
        topUp(ravi, "20.00");

        postJson("/api/transfers", ravi, Map.of("to", asha.email(), "amount", "20.01"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Insufficient funds"));

        assertMoney(balanceOf(ravi), "20.00");
        assertMoney(balanceOf(asha), "0.00");
    }

    @Test
    void canSendTheWholeBalance() throws Exception {
        TestUser ravi = signup("Ravi");
        TestUser asha = signup("Asha");
        topUp(ravi, "20.00");
        pay(ravi, asha, "20.00", "Everything");
        assertMoney(balanceOf(ravi), "0.00");
    }

    @Test
    void recipientMustExist() throws Exception {
        TestUser ravi = signup("Ravi");
        topUp(ravi, "20.00");
        postJson("/api/transfers", ravi, Map.of("to", uniqueEmail("nobody"), "amount", "5.00"))
                .andExpect(status().isNotFound());
    }

    @Test
    void cannotPayYourself() throws Exception {
        TestUser ravi = signup("Ravi");
        topUp(ravi, "20.00");
        postJson("/api/transfers", ravi, Map.of("to", ravi.email(), "amount", "5.00"))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void amountMustBeGivenInWholeCents() throws Exception {
        TestUser ravi = signup("Ravi");
        TestUser asha = signup("Asha");
        topUp(ravi, "20.00");
        postJson("/api/transfers", ravi, Map.of("to", asha.email(), "amount", "1.005"))
                .andExpect(status().isBadRequest());
        postJson("/api/transfers", ravi, Map.of("to", asha.email()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void paymentWithAnIdempotencyKeyIsAccepted() throws Exception {
        TestUser ravi = signup("Ravi");
        TestUser asha = signup("Asha");
        topUp(ravi, "20.00");
        mvc.perform(jsonRequest(post("/api/transfers"), Map.of("to", asha.email(), "amount", "5.00"))
                        .header("Authorization", ravi.bearer())
                        .header("Idempotency-Key", "order-1234"))
                .andExpect(status().isCreated());
        assertMoney(balanceOf(asha), "5.00");
    }

    @Test
    void idempotencyKeyMustNotBeTooLong() throws Exception {
        TestUser ravi = signup("Ravi");
        TestUser asha = signup("Asha");
        topUp(ravi, "20.00");
        mvc.perform(jsonRequest(post("/api/transfers"), Map.of("to", asha.email(), "amount", "5.00"))
                        .header("Authorization", ravi.bearer())
                        .header("Idempotency-Key", "k".repeat(65)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void sendingNeedsAToken() throws Exception {
        mvc.perform(jsonRequest(post("/api/transfers"), Map.of("to", "a@example.test", "amount", "5.00")))
                .andExpect(status().isUnauthorized());
    }
}
