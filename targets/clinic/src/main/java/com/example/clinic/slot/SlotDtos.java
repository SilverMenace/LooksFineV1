package com.example.clinic.slot;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.Instant;

public final class SlotDtos {

    private SlotDtos() {
    }

    public record PublishSlotRequest(
            @NotNull Instant startsAt,
            @NotNull @Min(5) @Max(240) Integer durationMinutes,
            @Min(1) @Max(20) Integer capacity,
            @NotNull @DecimalMin("0.01") @DecimalMax("1000.00") @Digits(integer = 4, fraction = 2) BigDecimal fee) {
    }

    public record SlotResponse(Long id, Long doctorId, String doctorName, String specialty, Instant startsAt,
            int durationMinutes, int capacity, int available, BigDecimal fee) {
    }
}
