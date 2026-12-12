package com.kasa.estate_management.payment.credit;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public class CreditDtos {

    /** Where a tenant's credit stands after an action, and how much of it an action just used. */
    public record CreditState(UUID tenantId, String tenantName, BigDecimal balance, BigDecimal applied) {}

    public record CreditHolder(UUID tenantId, String tenantName, BigDecimal balance, long openInvoices, Instant lastEntry) {}

    public record CreditEntry(UUID id, String kind, BigDecimal amount, String note, Instant createdAt,
                              String createdBy, LocalDate invoiceMonth) {}

    public record CreditHistory(UUID tenantId, String tenantName, BigDecimal balance, List<CreditEntry> entries) {}

    public record HoldRequest(
        UUID tenantId,
        @Size(max = 500, message = "The note is too long (500 characters at most)") String note
    ) {}

    public record RefundRequest(
        @NotNull(message = "Amount is required") @DecimalMin(value = "0.01", message = "Amount must be more than zero") BigDecimal amount,
        @NotBlank(message = "A note is required") @Size(max = 500, message = "The note is too long (500 characters at most)") String note
    ) {}
}
