package com.example.clinic;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AppointmentApiTest extends ApiTest {

    @Test
    void bothSidesCanReadTheAppointment() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long id = book(asha, publishSlot(doctor, "45.00").get("id").asLong()).get("id").asLong();

        for (TestUser party : new TestUser[] {asha, doctor}) {
            appointmentRequest(party, id)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(id))
                    .andExpect(jsonPath("$.status").value("BOOKED"))
                    .andExpect(jsonPath("$.fee").value(45.0))
                    .andExpect(jsonPath("$.refunded").value(0.0))
                    .andExpect(jsonPath("$.doctor.id").value(doctor.id()))
                    .andExpect(jsonPath("$.patient.id").value(asha.id()));
        }
    }

    @Test
    void missingAppointmentIsNotFound() throws Exception {
        TestUser asha = patient("Asha");
        appointmentRequest(asha, Long.MAX_VALUE).andExpect(status().isNotFound());
    }

    @Test
    void listShowsMyAppointmentsNewestFirst() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long first = book(asha, publishSlot(doctor, "20.00").get("id").asLong()).get("id").asLong();
        long second = book(asha, publishSlot(doctor, "20.00").get("id").asLong()).get("id").asLong();

        assertThat(appointmentIds(asha)).containsExactly(second, first);
        assertThat(appointmentIds(doctor)).containsExactly(second, first);
    }

    @Test
    void listIsEmptyWithoutAppointments() throws Exception {
        TestUser asha = patient("Asha");
        assertThat(appointmentIds(asha)).isEmpty();
    }

    @Test
    void patientCanCancelAndGetTheFeeBack() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long slotId = publishSlot(doctor, "45.00").get("id").asLong();
        long id = book(asha, slotId).get("id").asLong();
        assertMoney(creditOf(asha), "55.00");
        assertThat(seatsLeft(asha, doctor, slotId)).isEqualTo(0);

        cancelRequest(asha, id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.refunded").value(45.0));

        assertMoney(creditOf(asha), "100.00");
        assertThat(seatsLeft(asha, doctor, slotId)).isEqualTo(1);
    }

    @Test
    void doctorCanCancelAnAppointment() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long id = book(asha, publishSlot(doctor, "45.00").get("id").asLong()).get("id").asLong();

        cancelRequest(doctor, id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        assertMoney(creditOf(asha), "100.00");
        appointmentRequest(asha, id).andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void cancelledAppointmentCannotBeCancelledAgain() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long id = book(asha, publishSlot(doctor, "45.00").get("id").asLong()).get("id").asLong();
        cancelRequest(asha, id).andExpect(status().isOk());

        cancelRequest(asha, id).andExpect(status().isConflict());
        cancelRequest(doctor, id).andExpect(status().isConflict());
        assertMoney(creditOf(asha), "100.00");
    }

    @Test
    void appointmentThatHasStartedCannotBeCancelled() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long slotId = publishSlot(doctor, "45.00").get("id").asLong();
        long id = book(asha, slotId).get("id").asLong();
        startSlotAlready(slotId);

        cancelRequest(asha, id).andExpect(status().isUnprocessableContent());
        assertMoney(creditOf(asha), "55.00");
        appointmentRequest(asha, id).andExpect(jsonPath("$.status").value("BOOKED"));
    }

    @Test
    void cancelledSeatCanBeBookedByAnotherPatient() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        TestUser ravi = patient("Ravi");
        topUp(asha, "50.00");
        topUp(ravi, "50.00");
        long slotId = publishSlot(doctor, "20.00").get("id").asLong();
        long id = book(asha, slotId).get("id").asLong();
        bookRequest(ravi, slotId).andExpect(status().isConflict());

        cancelRequest(asha, id).andExpect(status().isOk());

        JsonNode booked = book(ravi, slotId);
        assertThat(booked.get("patient").get("name").asString()).isEqualTo("Ravi");
        assertMoney(creditOf(ravi), "30.00");
    }

    @Test
    void patientCanBookAgainAfterCancelling() throws Exception {
        TestUser doctor = doctor("Dr Mehta");
        TestUser asha = patient("Asha");
        topUp(asha, "100.00");
        long slotId = publishSlot(doctor, "30.00").get("id").asLong();
        long first = book(asha, slotId).get("id").asLong();
        cancelRequest(asha, first).andExpect(status().isOk());

        long second = book(asha, slotId).get("id").asLong();

        assertThat(second).isNotEqualTo(first);
        assertMoney(creditOf(asha), "70.00");
    }
}
