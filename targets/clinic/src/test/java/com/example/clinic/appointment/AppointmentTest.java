package com.example.clinic.appointment;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class AppointmentTest {

    private final Appointment appointment = new Appointment(1L, 2L, 3L, new BigDecimal("40.00"), null);

    @Test
    void newAppointmentIsBooked() {
        assertThat(appointment.getStatus()).isEqualTo(Appointment.Status.BOOKED);
        assertThat(appointment.getFee()).isEqualByComparingTo("40.00");
    }

    @Test
    void involvesItsPatientAndItsDoctor() {
        assertThat(appointment.involves(2L)).isTrue();
        assertThat(appointment.involves(3L)).isTrue();
        assertThat(appointment.involves(4L)).isFalse();
    }

    @Test
    void cancellingMarksItCancelled() {
        appointment.cancel(Instant.parse("2030-01-01T10:00:00Z"));
        assertThat(appointment.getStatus()).isEqualTo(Appointment.Status.CANCELLED);
    }

    @Test
    void partiesKnowWhoTheyInclude() {
        Parties parties = new Parties(2L, 3L);
        assertThat(parties.includes(2L)).isTrue();
        assertThat(parties.includes(3L)).isTrue();
        assertThat(parties.includes(9L)).isFalse();
    }
}
