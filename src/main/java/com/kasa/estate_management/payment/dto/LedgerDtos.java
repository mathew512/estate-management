package com.kasa.estate_management.payment.dto;

import com.kasa.estate_management.payment.model.PaymentMethod;
import com.kasa.estate_management.payment.model.PaymentStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public class LedgerDtos {

    public record PaymentListItem(
        UUID id,
        Instant createdAt,
        Instant paidAt,
        PaymentMethod method,
        PaymentStatus status,
        BigDecimal amount,
        BigDecimal receivedAmount,
        String reference,
        String mpesaReceiptNumber,
        String resultDescription,
        boolean needsReconciliation,
        boolean stuck,
        int checkAttempts,
        Instant lastCheckedAt,
        Instant reconciledAt,
        String reconciledBy,
        String reconciliationNote,
        UUID invoiceId,
        LocalDate periodMonth,
        String propertyName,
        String unitNumber,
        UUID tenantId,
        String tenantName
    ) {}

    /** An open invoice of the same tenant that a payment could be applied to. */
    public record CandidateInvoice(
        UUID id,
        LocalDate periodMonth,
        String propertyName,
        String unitNumber,
        BigDecimal balance
    ) {}

    public record ReconcileRequest(
        @NotNull(message = "Choose an invoice") UUID invoiceId,
        @Size(max = 500, message = "The note is too long (500 characters at most)") String note
    ) {}

    public record ResolveRequest(
        @NotBlank(message = "A note is required")
        @Size(max = 500, message = "The note is too long (500 characters at most)") String note
    ) {}
}
