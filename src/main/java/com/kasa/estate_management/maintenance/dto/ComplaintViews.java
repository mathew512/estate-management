package com.kasa.estate_management.maintenance.dto;

import com.kasa.estate_management.maintenance.model.ComplaintCategory;
import com.kasa.estate_management.maintenance.model.ComplaintPriority;
import com.kasa.estate_management.maintenance.model.ComplaintStatus;

import java.time.Instant;
import java.util.UUID;

public class ComplaintViews {

    /** A complaint with the names staff need, for lists and the complaint page. */
    public record ComplaintView(
        UUID id,
        UUID propertyId,
        String propertyName,
        UUID unitId,
        String unitNumber,
        UUID tenantId,
        String tenantName,
        ComplaintCategory category,
        String title,
        String description,
        ComplaintPriority priority,
        ComplaintStatus status,
        UUID assignedToId,
        String assignedToName,
        String resolutionNotes,
        Instant resolvedAt,
        Instant createdAt,
        Instant updatedAt
    ) {}
}
