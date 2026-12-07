package com.kasa.estate_management.publicsite;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public class EnquiryDtos {

    public enum EnquiryStatus { NEW, CONTACTED, CLOSED }

    public record EnquiryItem(
        UUID id,
        String kind,
        EnquiryStatus status,
        String fullName,
        String phoneNumber,
        String email,
        String message,
        UUID unitId,
        String unitLabel,
        String note,
        String handledBy,
        Instant createdAt,
        Instant updatedAt
    ) {}

    public record UpdateEnquiryRequest(
        @NotNull(message = "Status is required") EnquiryStatus status,
        @Size(max = 1000, message = "The note is too long (1000 characters at most)") String note
    ) {}
}
