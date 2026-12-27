package com.example.payments.transfer;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;

public final class TransferDtos {

    private TransferDtos() {
    }

    public record TransferRequest(
            @NotBlank @Email String to,
            @NotNull @DecimalMin("0.01") @Digits(integer = 12, fraction = 2) BigDecimal amount,
            @Size(max = 140) String note) {
    }

    public record RefundRequest(@DecimalMin("0.01") @Digits(integer = 12, fraction = 2) BigDecimal amount) {
    }

    public record Party(String name, String email) {
    }

    public record Receipt(Long id, Party from, Party to, BigDecimal amount, String note, BigDecimal refunded,
            Instant createdAt) {
    }

    public record RefundReceipt(Long id, Long paymentId, BigDecimal amount, BigDecimal totalRefunded,
            Instant createdAt) {
    }
}
