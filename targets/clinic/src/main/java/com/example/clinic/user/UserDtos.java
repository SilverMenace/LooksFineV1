package com.example.clinic.user;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class UserDtos {

    private UserDtos() {
    }

    public record SignupRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 8, max = 72) String password,
            @NotBlank @Size(max = 80) String displayName) {
    }

    public record LoginRequest(@NotBlank @Size(max = 254) String email, @NotBlank @Size(max = 72) String password) {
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

    public record AdminUserView(Long id, String email, String displayName, Role role, boolean active,
            Instant createdAt) {
        static AdminUserView of(User user) {
            return new AdminUserView(user.getId(), user.getEmail(), user.getDisplayName(), user.getRole(),
                    user.isActive(), user.getCreatedAt());
        }
    }

    public record CreateDoctorRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 8, max = 72) String password,
            @NotBlank @Size(max = 80) String displayName,
            @NotBlank @Size(max = 80) String specialty) {
    }

    public record ResetRequest(@NotBlank @Email @Size(max = 254) String email) {
    }

    public record ResetConfirmation(@NotBlank @Size(max = 200) String token,
            @NotBlank @Size(min = 8, max = 72) String newPassword) {
    }
}
