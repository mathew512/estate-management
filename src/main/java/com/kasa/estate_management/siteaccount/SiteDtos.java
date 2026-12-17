package com.kasa.estate_management.siteaccount;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public class SiteDtos {

    public record RegisterRequest(
        @NotBlank(message = "Your name is required")
        @Size(max = 100, message = "Your name is too long") String fullName,
        @NotBlank(message = "Your email is required")
        @Email(message = "Enter a valid email address")
        @Size(max = 150, message = "Your email is too long") String email,
        @NotBlank(message = "Your phone number is required")
        @Pattern(regexp = "^\\+?[0-9][0-9 ()-]{6,19}$", message = "Enter a valid phone number") String phoneNumber,
        @NotBlank(message = "Choose a password")
        @Size(min = 8, max = 64, message = "The password must be 8 to 64 characters") String password,
        @NotNull(message = "Please agree to the privacy notice")
        @AssertTrue(message = "Please agree to the privacy notice") Boolean consent
    ) {}

    public record LoginRequest(
        @NotBlank(message = "Your email is required") String email,
        @NotBlank(message = "Your password is required") String password
    ) {}

    /** Step one of a forgotten password: ask for a code. */
    public record ResetRequest(
        @NotBlank(message = "Your email is required")
        @Email(message = "Enter a valid email address") String email
    ) {}

    /** Step two: the code from the SMS and the new password. */
    public record ConfirmResetRequest(
        @NotBlank(message = "Your email is required") String email,
        @NotBlank(message = "Type the code from the SMS")
        @Pattern(regexp = "^\\s*[0-9]{6}\\s*$", message = "The code has 6 digits") String code,
        @NotBlank(message = "Choose a new password")
        @Size(min = 8, max = 64, message = "The password must be 8 to 64 characters") String newPassword
    ) {}

    public record AdminPasswordRequest(
        @NotBlank(message = "Type the new password")
        @Size(min = 8, max = 64, message = "The password must be 8 to 64 characters") String newPassword
    ) {}

    public record AccountResponse(UUID id, String fullName, String email, String phoneNumber) {}

    public record SessionResponse(String token, AccountResponse account) {}

    public record AccountListItem(UUID id, String fullName, String email, String phoneNumber,
                                  Instant createdAt, Instant lastLoginAt, long enquiries) {}
}
