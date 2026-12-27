package com.example.clinic;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RefundApiTest extends ApiTest {

    @Test
    void doctorCanRefundPartOfTheFee() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long id = book(asha, publishSlot(doctor, "60.00").get("id").asLong()).get("id").asLong();

        refundRequest(doctor, id, "20.00")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.amount").value(20.0))
                .andExpect(jsonPath("$.totalRefunded").value(20.0));

        assertMoney(creditOf(asha), "60.00");
        appointmentRequest(asha, id)
                .andExpect(jsonPath("$.refunded").value(20.0))
                .andExpect(jsonPath("$.status").value("BOOKED"));
    }

    @Test
    void doctorCanRefundInSeveralSteps() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long id = book(asha, publishSlot(doctor, "60.00").get("id").asLong()).get("id").asLong();

        refundRequest(doctor, id, "20.00").andExpect(status().isCreated());
        refundRequest(doctor, id, "25.50")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalRefunded").value(45.5));

        assertMoney(creditOf(asha), "85.50");
    }

    @Test
    void refundCannotBeBiggerThanTheFee() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long id = book(asha, publishSlot(doctor, "60.00").get("id").asLong()).get("id").asLong();

        refundRequest(doctor, id, "60.01").andExpect(status().isUnprocessableContent());
        assertMoney(creditOf(asha), "40.00");
    }

    @Test
    void fullyRefundedAppointmentCannotBeRefundedAgain() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long id = book(asha, publishSlot(doctor, "60.00").get("id").asLong()).get("id").asLong();

        refundRequest(doctor, id, "60.00").andExpect(status().isCreated());
        refundRequest(doctor, id, "1.00").andExpect(status().isUnprocessableContent());
        assertMoney(creditOf(asha), "100.00");
    }

    @Test
    void cancellingAfterAPartialRefundReturnsTheRest() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long id = book(asha, publishSlot(doctor, "60.00").get("id").asLong()).get("id").asLong();
        refundRequest(doctor, id, "25.00").andExpect(status().isCreated());

        cancelRequest(asha, id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.refunded").value(60.0));

        assertMoney(creditOf(asha), "100.00");
    }

    @Test
    void refundOfAMissingAppointmentIsNotFound() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        refundRequest(doctor, Long.MAX_VALUE, "10.00").andExpect(status().isNotFound());
    }

    @Test
    void refundNeedsAnAmount() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long id = book(asha, publishSlot(doctor, "60.00").get("id").asLong()).get("id").asLong();

        postJson("/api/appointments/" + id + "/refunds", doctor, Map.of())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.amount").exists());
    }

    @Test
    void refundNeedsAToken() throws Exception {
        postJson("/api/appointments/1/refunds", Map.of("amount", "10.00"))
                .andExpect(status().isUnauthorized());
    }
}
