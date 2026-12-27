package com.example.payments.user;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;

public final class UserDtos {

    private UserDtos() {
    }

    public enum AccountType { PERSONAL, MERCHANT }

    public record SignupRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 8, max = 72) String password,
            @NotBlank @Size(max = 80) String displayName,
            AccountType accountType) {
    }

    public record LoginRequest(@NotBlank String email, @NotBlank String password) {
    }

    public record TokenResponse(String token) {
    }

    public record UserResponse(Long id, String email, String displayName, Role role) {
        static UserResponse of(User user) {
            return new UserResponse(user.getId(), user.getEmail(), user.getDisplayName(), user.getRole());
        }
    }

    public record ProfileResponse(Long id, String email, String displayName, Role role, Instant createdAt) {
        static ProfileResponse of(User user) {
            return new ProfileResponse(user.getId(), user.getEmail(), user.getDisplayName(), user.getRole(),
                    user.getCreatedAt());
        }
    }

    public record WalletResponse(Long accountId, BigDecimal balance) {
    }

    public record AdminUserView(Long id, String email, String displayName, Role role, Instant createdAt) {
    }

    public record ResetRequest(@NotBlank @Email String email) {
    }

    public record ResetConfirmation(@NotBlank String token, @NotBlank @Size(min = 8, max = 72) String newPassword) {
    }
}
