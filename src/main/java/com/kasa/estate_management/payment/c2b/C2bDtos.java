package com.kasa.estate_management.payment.c2b;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public class C2bDtos {

    public record C2bItem(
        UUID id,
        String transId,
        Instant receivedAt,
        Instant transTime,
        BigDecimal amount,
        BigDecimal appliedAmount,
        BigDecimal unappliedAmount,
        String billRef,
        String payer,
        String status,
        String note,
        UUID tenantId,
        String tenantName,
        String unitLabel,
        Instant resolvedAt,
        String resolvedBy
    ) {}

    public record C2bAssignRequest(
        @NotNull(message = "Choose an invoice") UUID invoiceId,
        @Size(max = 500, message = "The note is too long (500 characters at most)") String note
    ) {}

    public record C2bResolveRequest(
        @NotBlank(message = "A note is required")
        @Size(max = 500, message = "The note is too long (500 characters at most)") String note
    ) {}

    public record SimulateRequest(
        @NotBlank(message = "Choose PAYBILL or TILL") String kind,
        @NotNull(message = "Amount is required") @DecimalMin(value = "1", message = "Amount must be at least 1") BigDecimal amount,
        String account,
        String phone
    ) {}
}
