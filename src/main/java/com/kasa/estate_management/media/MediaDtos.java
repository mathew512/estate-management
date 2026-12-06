package com.kasa.estate_management.media;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public class MediaDtos {

    public record PhotoSummary(UUID id, int width, int height, boolean cover) {}

    public record UnitMedia(UUID unitId, Integer bedrooms, Integer bathrooms, String description,
                            int photoCount, UUID coverPhotoId) {}

    public record DetailsRequest(
        @Min(value = 0, message = "Cannot be negative") @Max(value = 20, message = "At most 20") Integer bedrooms,
        @Min(value = 0, message = "Cannot be negative") @Max(value = 20, message = "At most 20") Integer bathrooms,
        @Size(max = 1000, message = "At most 1000 characters") String description
    ) {}
}
