package com.kasa.estate_management.property.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

public class PropertyDtos {

    public record CreatePropertyRequest(
        @NotBlank(message = "Property name is required") String name,
        @NotBlank(message = "Location is required") String location
    ) {}

    public record SetListingRequest(
        @NotNull(message = "publicListing is required") Boolean publicListing
    ) {}

    public record PropertyResponse(
        UUID id,
        String name,
        String location,
        boolean publicListing,
        Instant createdAt
    ) {}
}
