package com.kasa.estate_management.auth.dto;

import com.kasa.estate_management.auth.model.Role;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

public class UserAdminDtos {

    public record UserSummary(
        UUID id,
        String fullName,
        String email,
        String phoneNumber,
        Role role,
        boolean active,
        Instant createdAt
    ) {}

    public record CreateStaffRequest(
        @NotBlank(message = "Full name is required") String fullName,
        @NotBlank @Email(message = "A valid email is required") String email,
        String phoneNumber,
        @NotBlank(message = "Password is required") String password,
        @NotNull(message = "Role is required") Role role
    ) {}

    public record SetActiveRequest(@NotNull(message = "active is required") Boolean active) {}

    public record ResetPasswordRequest(@NotBlank(message = "New password is required") String newPassword) {}

    public record ChangePasswordRequest(
        @NotBlank(message = "Current password is required") String currentPassword,
        @NotBlank(message = "New password is required") String newPassword
    ) {}

    public record TokenResponse(String token) {}
}
