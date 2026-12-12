package com.kasa.estate_management.payment.deposit;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public class DepositDtos {

    public record DepositListItem(
        UUID leaseId,
        UUID tenantId,
        String tenantName,
        String propertyName,
        String unitNumber,
        String leaseStatus,
        LocalDate startDate,
        LocalDate endDate,
        BigDecimal expected,
        BigDecimal received,
        BigDecimal held
    ) {}

    /** createdBy is left empty for the tenant's own view. */
    public record DepositEntry(
        UUID id,
        String kind,
        String category,
        BigDecimal amount,
        String note,
        Instant createdAt,
        String createdBy,
        LocalDate invoiceMonth
    ) {}

    public record DepositStatement(
        UUID leaseId,
        String tenantName,
        String propertyName,
        String unitNumber,
        String leaseStatus,
        LocalDate startDate,
        LocalDate endDate,
        BigDecimal expected,
        BigDecimal received,
        BigDecimal held,
        BigDecimal unpaidInvoices,
        List<DepositEntry> entries,
        LocalDate asOf,
        String companyName,
        String companyContact
    ) {}

    /** Where a deposit stands after an action, and how much of it an action just used for invoices. */
    public record DepositState(UUID leaseId, BigDecimal expected, BigDecimal received, BigDecimal held, BigDecimal applied) {}

    public record ReceiveRequest(
        @NotNull(message = "Amount is required") @DecimalMin(value = "0.01", message = "Amount must be more than zero") BigDecimal amount,
        @NotBlank(message = "A note is required: say how the deposit was paid")
        @Size(max = 500, message = "The note is too long (500 characters at most)") String note
    ) {}

    public record DeductRequest(
        @NotNull(message = "Amount is required") @DecimalMin(value = "0.01", message = "Amount must be more than zero") BigDecimal amount,
        @NotBlank(message = "Choose a reason") String category,
        @NotBlank(message = "A note is required: say what the deduction is for")
        @Size(max = 500, message = "The note is too long (500 characters at most)") String note
    ) {}

    /** The amount is optional: left out, as much as the unpaid invoices need (or the deposit holds) is used. */
    public record ApplyRequest(
        @DecimalMin(value = "0.01", message = "Amount must be more than zero") BigDecimal amount
    ) {}

    public record RefundRequest(
        @NotNull(message = "Amount is required") @DecimalMin(value = "0.01", message = "Amount must be more than zero") BigDecimal amount,
        @NotBlank(message = "A note is required: say how and when the refund was paid")
        @Size(max = 500, message = "The note is too long (500 characters at most)") String note
    ) {}
}
