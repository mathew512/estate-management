package com.kasa.estate_management.payment.dto;

import com.kasa.estate_management.payment.model.PaymentMethod;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public class StatementDtos {

    /** One row of a statement. A charge or a payment is null where it does not apply. */
    public record StatementLine(
        LocalDate date,
        String kind,
        String description,
        BigDecimal charge,
        BigDecimal payment,
        BigDecimal balance,
        UUID invoiceId,
        UUID paymentId
    ) {}

    public record StatementResponse(
        UUID tenantId,
        String tenantName,
        LocalDate from,
        LocalDate to,
        LocalDate asOf,
        BigDecimal openingBalance,
        List<StatementLine> lines,
        BigDecimal totalCharges,
        BigDecimal totalPayments,
        BigDecimal closingBalance,
        String companyName,
        String companyContact
    ) {}

    public record ReceiptResponse(
        UUID paymentId,
        String receiptNumber,
        Instant issuedAt,
        String tenantName,
        String propertyName,
        String unitNumber,
        LocalDate periodMonth,
        BigDecimal amount,
        PaymentMethod method,
        String reference,
        BigDecimal invoiceTotal,
        BigDecimal invoicePaid,
        BigDecimal invoiceBalance,
        String invoiceStatus,
        LocalDate asOf,
        String companyName,
        String companyContact
    ) {}

    /** A tenant's own applied payment, for their list of receipts. */
    public record TenantPaymentItem(
        UUID id,
        String receiptNumber,
        Instant paidAt,
        BigDecimal amount,
        PaymentMethod method,
        String reference,
        String propertyName,
        String unitNumber,
        LocalDate periodMonth
    ) {}
}
