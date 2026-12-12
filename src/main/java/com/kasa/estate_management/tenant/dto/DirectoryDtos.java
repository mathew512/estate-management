package com.kasa.estate_management.tenant.dto;

import com.kasa.estate_management.tenant.model.LeaseStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public class DirectoryDtos {

    public record TenantListItem(
        UUID id,
        String fullName,
        String phoneNumber,
        String email,
        boolean active,
        boolean hasLogin,
        String currentUnits,
        Instant createdAt
    ) {}

    public record LeaseListItem(
        UUID id,
        LeaseStatus status,
        UUID propertyId,
        String propertyName,
        UUID unitId,
        String unitNumber,
        UUID tenantId,
        String tenantName,
        LocalDate startDate,
        LocalDate endDate,
        BigDecimal monthlyRent,
        BigDecimal depositAmount,
        String paymentCode
    ) {}
}
