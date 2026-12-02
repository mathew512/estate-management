package com.kasa.estate_management.billing.dto;

import com.kasa.estate_management.billing.model.InvoiceStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public class InvoiceViews {

    /** An invoice with the names staff need to recognise it, for lists and the invoice page. */
    public record InvoiceListItem(
        UUID id,
        UUID leaseId,
        UUID propertyId,
        String propertyName,
        String unitNumber,
        UUID tenantId,
        String tenantName,
        LocalDate periodMonth,
        BigDecimal rentAmount,
        BigDecimal utilityAmount,
        BigDecimal penaltyAmount,
        BigDecimal totalAmount,
        BigDecimal amountPaid,
        BigDecimal balance,
        InvoiceStatus status,
        LocalDate dueDate
    ) {}
}
