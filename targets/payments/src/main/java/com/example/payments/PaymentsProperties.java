package com.example.payments;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties("payments")
public record PaymentsProperties(
        @NotBlank @Size(min = 32) String jwtSecret,
        @NotNull Duration tokenLifetime,
        @NotBlank @Size(min = 16) String webhookSecret,
        @NotBlank String resetLinkBase,
        Admin admin) {

    public record Admin(String email, String password) {
    }
}
