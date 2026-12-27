package com.example.clinic.appointment;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.Instant;

public final class AppointmentDtos {

    private AppointmentDtos() {
    }

    public record BookingRequest(@NotNull @Positive Long slotId) {
    }

    public record RefundRequest(
            @NotNull @DecimalMin("0.01") @DecimalMax("1000.00") @Digits(integer = 4, fraction = 2) BigDecimal amount) {
    }

    public record Party(Long id, String name) {
    }

    public record AppointmentResponse(Long id, Appointment.Status status, Long slotId, Instant startsAt,
            int durationMinutes, Party doctor, Party patient, BigDecimal fee, BigDecimal refunded,
            Instant createdAt) {
    }

    public record RefundReceipt(Long id, Long appointmentId, BigDecimal amount, BigDecimal totalRefunded,
            Instant createdAt) {
    }
}
