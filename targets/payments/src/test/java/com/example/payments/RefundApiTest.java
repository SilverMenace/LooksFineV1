package com.example.payments;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RefundApiTest extends ApiTest {

    @Test
    void merchantCanRefundAPaymentInFull() throws Exception {
        TestUser customer = signup("Ravi");
        TestUser shop = merchant("Corner Shop");
        topUp(customer, "50.00");
        long payment = pay(customer, shop, "30.00", "Order 17").get("id").asLong();

        mvc.perform(post("/api/transfers/{id}/refunds", payment).header("Authorization", shop.bearer()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.amount").value(30.0))
                .andExpect(jsonPath("$.totalRefunded").value(30.0));

        assertMoney(balanceOf(customer), "50.00");
        assertMoney(balanceOf(shop), "0.00");
    }

    @Test
    void merchantCanRefundPartOfAPayment() throws Exception {
        TestUser customer = signup("Ravi");
        TestUser shop = merchant("Corner Shop");
        topUp(customer, "50.00");
        long payment = pay(customer, shop, "30.00", "Order 18").get("id").asLong();

        postJson("/api/transfers/" + payment + "/refunds", shop, Map.of("amount", "12.50"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalRefunded").value(12.5));

        assertMoney(balanceOf(customer), "32.50");
        assertMoney(balanceOf(shop), "17.50");
        mvc.perform(get("/api/transfers/{id}", payment).header("Authorization", customer.bearer()))
                .andExpect(jsonPath("$.refunded").value(12.5));
    }

    @Test
    void refundCannotBeBiggerThanThePayment() throws Exception {
        TestUser customer = signup("Ravi");
        TestUser shop = merchant("Corner Shop");
        topUp(customer, "50.00");
        topUp(shop, "100.00");
        long payment = pay(customer, shop, "30.00", "Order 19").get("id").asLong();

        postJson("/api/transfers/" + payment + "/refunds", shop, Map.of("amount", "30.01"))
                .andExpect(status().isUnprocessableContent());
        assertMoney(balanceOf(customer), "20.00");
    }

    @Test
    void fullyRefundedPaymentCannotBeRefundedAgain() throws Exception {
        TestUser customer = signup("Ravi");
        TestUser shop = merchant("Corner Shop");
        topUp(customer, "50.00");
        long payment = pay(customer, shop, "30.00", "Order 20").get("id").asLong();

        mvc.perform(post("/api/transfers/{id}/refunds", payment).header("Authorization", shop.bearer()))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/transfers/{id}/refunds", payment).header("Authorization", shop.bearer()))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void paymentsBetweenFriendsCannotBeRefunded() throws Exception {
        TestUser ravi = signup("Ravi");
        TestUser asha = signup("Asha");
        topUp(ravi, "50.00");
        long payment = pay(ravi, asha, "10.00", "Cinema").get("id").asLong();

        mvc.perform(post("/api/transfers/{id}/refunds", payment).header("Authorization", asha.bearer()))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void refundOfAMissingPaymentIsNotFound() throws Exception {
        TestUser shop = merchant("Corner Shop");
        mvc.perform(post("/api/transfers/{id}/refunds", Long.MAX_VALUE).header("Authorization", shop.bearer()))
                .andExpect(status().isNotFound());
    }
}
