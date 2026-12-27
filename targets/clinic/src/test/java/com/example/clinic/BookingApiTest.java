package com.example.clinic;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BookingApiTest extends ApiTest {

    @Test
    void patientBooksASlot() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long slotId = publishSlot(doctor, "45.00").get("id").asLong();

        JsonNode appointment = book(asha, slotId);

        assertThat(appointment.get("status").asString()).isEqualTo("BOOKED");
        assertThat(appointment.get("slotId").asLong()).isEqualTo(slotId);
        assertThat(appointment.get("doctor").get("name").asString()).isEqualTo("Dr Mehta");
        assertThat(appointment.get("patient").get("name").asString()).isEqualTo("Asha");
        assertMoney(appointment.get("fee").decimalValue(), "45.00");
        assertMoney(appointment.get("refunded").decimalValue(), "0.00");
        assertMoney(creditOf(asha), "55.00");
    }

    @Test
    void aSlotWithTwoSeatsTakesTwoPatients() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        TestUser ravi = patient("Ravi");
        TestUser meera = patient("Meera");
        for (TestUser patient : new TestUser[] {asha, ravi, meera}) {
            topUp(patient, "50.00");
        }
        long slotId = publishSlot(doctor, Instant.now().plus(Duration.ofDays(2)), 30, 2, "20.00").get("id").asLong();

        book(asha, slotId);
        book(ravi, slotId);
        bookRequest(meera, slotId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("This slot is full"));
        assertMoney(creditOf(meera), "50.00");
    }

    @Test
    void fullSlotCannotBeBooked() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        TestUser ravi = patient("Ravi");
        topUp(asha, "50.00");
        topUp(ravi, "50.00");
        long slotId = publishSlot(doctor, "20.00").get("id").asLong();
        book(asha, slotId);

        bookRequest(ravi, slotId).andExpect(status().isConflict());

        assertMoney(creditOf(ravi), "50.00");
        assertMoney(creditOf(asha), "30.00");
    }

    @Test
    void patientCannotTakeTwoSeatsInOneSlot() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long slotId = publishSlot(doctor, Instant.now().plus(Duration.ofDays(2)), 30, 3, "20.00").get("id").asLong();
        book(asha, slotId);

        bookRequest(asha, slotId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("You already have a booking in this slot"));
        assertMoney(creditOf(asha), "80.00");
    }

    @Test
    void bookingNeedsEnoughCredit() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "10.00");
        long slotId = publishSlot(doctor, "45.00").get("id").asLong();

        bookRequest(asha, slotId)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Not enough clinic credit"));
        assertMoney(creditOf(asha), "10.00");
        assertThat(appointmentIds(asha)).isEmpty();
    }

    @Test
    void creditEqualToTheFeeIsEnough() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "45.00");
        book(asha, publishSlot(doctor, "45.00").get("id").asLong());
        assertMoney(creditOf(asha), "0.00");
    }

    @Test
    void slotThatHasStartedCannotBeBooked() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long slotId = publishSlot(doctor, "45.00").get("id").asLong();
        startSlotAlready(slotId);

        bookRequest(asha, slotId).andExpect(status().isUnprocessableContent());
        assertMoney(creditOf(asha), "100.00");
    }

    @Test
    void unknownSlotIsNotFound() throws Exception {
        TestUser asha = patient("Asha");
        bookRequest(asha, Long.MAX_VALUE).andExpect(status().isNotFound());
    }

    @Test
    void slotIdIsRequired() throws Exception {
        TestUser asha = patient("Asha");
        postJson("/api/appointments", asha, Map.of())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.slotId").exists());
    }

    @Test
    void doctorsCannotBook() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        long slotId = publishSlot(doctor, "45.00").get("id").asLong();
        bookRequest(doctor, slotId).andExpect(status().isForbidden());
    }

    @Test
    void bookingNeedsAToken() throws Exception {
        postJson("/api/appointments", Map.of("slotId", 1)).andExpect(status().isUnauthorized());
    }

    @Test
    void bookingWithAnIdempotencyKeyIsAccepted() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long slotId = publishSlot(doctor, "45.00").get("id").asLong();

        bookWithKey(asha, slotId, "booking-1234").andExpect(status().isCreated());
        assertMoney(creditOf(asha), "55.00");
    }

    @Test
    void idempotencyKeyMustNotBeEmptyOrTooLong() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long slotId = publishSlot(doctor, "45.00").get("id").asLong();

        bookWithKey(asha, slotId, "k".repeat(65)).andExpect(status().isBadRequest());
        bookWithKey(asha, slotId, " ").andExpect(status().isBadRequest());
        assertMoney(creditOf(asha), "100.00");
    }
}
