package com.kasa.estate_management.publicsite;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public class PublicDtos {

    /** Everything a visitor may see about a vacant unit. Nothing else is ever exposed. */
    public record PublicUnit(
        UUID id,
        String propertyName,
        String location,
        String unitNumber,
        BigDecimal monthlyRent,
        Integer bedrooms,
        Integer bathrooms,
        String description,
        List<UUID> photoIds
    ) {}

    public enum EnquiryKind { RENT, MANAGEMENT, OTHER }

    public record EnquiryRequest(
        @NotNull(message = "Please say what you are enquiring about") EnquiryKind kind,
        @NotBlank(message = "Your name is required")
        @Size(max = 100, message = "Your name is too long") String fullName,
        @NotBlank(message = "Your phone number is required")
        @Pattern(regexp = "^\\+?[0-9][0-9 ()-]{6,19}$", message = "Enter a valid phone number") String phoneNumber,
        @Email(message = "Enter a valid email address")
        @Size(max = 150, message = "Your email is too long") String email,
        @NotBlank(message = "Please write a short message")
        @Size(max = 2000, message = "Your message is too long (2000 characters at most)") String message,
        UUID unitId,
        @NotNull(message = "Please agree to the privacy notice")
        @AssertTrue(message = "Please agree to the privacy notice") Boolean consent,
        /** A hidden field that people never see. Bots fill it in, and give themselves away. */
        String website
    ) {}
}
