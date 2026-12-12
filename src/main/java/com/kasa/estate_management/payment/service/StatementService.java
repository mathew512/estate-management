package com.kasa.estate_management.payment.service;

import com.kasa.estate_management.payment.dto.StatementDtos.ReceiptResponse;
import com.kasa.estate_management.payment.dto.StatementDtos.StatementResponse;
import com.kasa.estate_management.payment.dto.StatementDtos.TenantPaymentItem;
import com.kasa.estate_management.payment.model.PaymentMethod;
import com.kasa.estate_management.payment.service.StatementBuilder.Entry;
import com.kasa.estate_management.payment.service.StatementBuilder.Result;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Receipts and statements. A receipt exists only for money that was actually applied to an invoice. */
@Service
public class StatementService {

    private static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH);
    private static final int PAYMENT_LIMIT = 200;

    private record ReceiptRow(long receiptNo, Instant at, BigDecimal amount, PaymentMethod method, String reference,
                              LocalDate periodMonth, BigDecimal total, BigDecimal paid, String invoiceStatus,
                              String property, String unit, UUID tenantId, String tenantName,
                              String status, boolean needsReconciliation) {}

    private final JdbcClient jdbc;
    private final String companyName;
    private final String companyContact;

    public StatementService(DataSource dataSource,
                            @Value("${app.company-name:Kasa Estate}") String companyName,
                            @Value("${app.company-contact:}") String companyContact) {
        this.jdbc = JdbcClient.create(dataSource);
        this.companyName = companyName;
        this.companyContact = companyContact == null ? "" : companyContact.trim();
    }

    @Transactional(readOnly = true)
    public StatementResponse statement(UUID tenantId, LocalDate from, LocalDate to) {
        if (from != null && to != null && to.isBefore(from)) {
            throw new IllegalArgumentException("The end date is before the start date");
        }
        String name = jdbc.sql("SELECT full_name FROM tenants WHERE id = :id")
            .param("id", tenantId)
            .query(String.class)
            .optional()
            .orElseThrow(() -> new IllegalArgumentException("Tenant not found: " + tenantId));

        List<Entry> entries = new ArrayList<>();

        entries.addAll(jdbc.sql("SELECT i.id, i.created_at, i.period_month, i.total_amount,"
                + " pr.name AS property_name, u.unit_number"
                + " FROM invoices i"
                + " JOIN leases l ON l.id = i.lease_id"
                + " JOIN units u ON u.id = l.unit_id"
                + " JOIN properties pr ON pr.id = u.property_id"
                + " WHERE l.tenant_id = :tenant")
            .param("tenant", tenantId)
            .query((rs, n) -> new Entry(
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                0,
                "INVOICE",
                "Invoice for " + MONTH.format(rs.getObject("period_month", LocalDate.class))
                    + " (" + rs.getString("property_name") + " / " + rs.getString("unit_number") + ")",
                rs.getBigDecimal("total_amount"),
                BigDecimal.ZERO,
                rs.getObject("id", UUID.class),
                null))
            .list());

        entries.addAll(jdbc.sql("SELECT p.id, COALESCE(p.paid_at, p.created_at) AS at, p.amount, p.method,"
                + " COALESCE(p.mpesa_receipt_number, p.reference) AS ref, p.invoice_id"
                + " FROM payments p"
                + " JOIN invoices i ON i.id = p.invoice_id"
                + " JOIN leases l ON l.id = i.lease_id"
                + " WHERE l.tenant_id = :tenant AND p.status = 'SUCCESS' AND NOT p.needs_reconciliation")
            .param("tenant", tenantId)
            .query((rs, n) -> {
                String ref = rs.getString("ref");
                String how = methodLabel(PaymentMethod.valueOf(rs.getString("method")));
                return new Entry(
                    rs.getObject("at", OffsetDateTime.class).toInstant(),
                    1,
                    "PAYMENT",
                    "Payment received (" + how + ((ref == null || ref.isBlank()) ? "" : ", ref " + ref) + ")",
                    BigDecimal.ZERO,
                    rs.getBigDecimal("amount"),
                    rs.getObject("invoice_id", UUID.class),
                    rs.getObject("id", UUID.class));
            })
            .list());

        Result result = StatementBuilder.build(entries, from, to);
        return new StatementResponse(tenantId, name, from, to, LocalDate.now(NAIROBI),
            result.opening(), result.lines(), result.totalCharges(), result.totalPayments(), result.closing(),
            companyName, companyContact);
    }

    /**
     * The receipt for one applied payment. With {@code onlyTenantId} set (a tenant asking), someone else's payment
     * and a payment that does not exist give exactly the same answer.
     */
    @Transactional(readOnly = true)
    public ReceiptResponse receipt(UUID paymentId, UUID onlyTenantId) {
        ReceiptRow row = jdbc.sql("SELECT p.receipt_no, COALESCE(p.paid_at, p.created_at) AS at, p.amount, p.method,"
                + " COALESCE(p.mpesa_receipt_number, p.reference) AS ref, p.status, p.needs_reconciliation,"
                + " i.period_month, i.total_amount, i.amount_paid, i.status AS invoice_status,"
                + " pr.name AS property_name, u.unit_number, t.id AS tenant_id, t.full_name AS tenant_name"
                + " FROM payments p"
                + " JOIN invoices i ON i.id = p.invoice_id"
                + " JOIN leases l ON l.id = i.lease_id"
                + " JOIN units u ON u.id = l.unit_id"
                + " JOIN properties pr ON pr.id = u.property_id"
                + " JOIN tenants t ON t.id = l.tenant_id"
                + " WHERE p.id = :id")
            .param("id", paymentId)
            .query((rs, n) -> new ReceiptRow(
                rs.getLong("receipt_no"),
                rs.getObject("at", OffsetDateTime.class).toInstant(),
                rs.getBigDecimal("amount"),
                PaymentMethod.valueOf(rs.getString("method")),
                rs.getString("ref"),
                rs.getObject("period_month", LocalDate.class),
                rs.getBigDecimal("total_amount"),
                rs.getBigDecimal("amount_paid"),
                rs.getString("invoice_status"),
                rs.getString("property_name"),
                rs.getString("unit_number"),
                rs.getObject("tenant_id", UUID.class),
                rs.getString("tenant_name"),
                rs.getString("status"),
                rs.getBoolean("needs_reconciliation")))
            .optional()
            .orElseThrow(() -> new IllegalArgumentException("Payment not found: " + paymentId));

        if (onlyTenantId != null && !onlyTenantId.equals(row.tenantId())) {
            throw new IllegalArgumentException("Payment not found: " + paymentId);
        }
        if (!"SUCCESS".equals(row.status()) || row.needsReconciliation()) {
            if (onlyTenantId != null) {
                throw new IllegalArgumentException("Payment not found: " + paymentId);
            }
            throw new IllegalArgumentException("No receipt is available for this payment: it was not applied to an invoice");
        }

        return new ReceiptResponse(paymentId, receiptNumber(row.receiptNo()), row.at(), row.tenantName(),
            row.property(), row.unit(), row.periodMonth(), row.amount(), row.method(), row.reference(),
            row.total(), row.paid(), row.total().subtract(row.paid()), row.invoiceStatus(),
            LocalDate.now(NAIROBI), companyName, companyContact);
    }

    /** A tenant's applied payments, newest first, for their list of receipts. */
    @Transactional(readOnly = true)
    public List<TenantPaymentItem> paymentsOf(UUID tenantId) {
        return jdbc.sql("SELECT p.id, p.receipt_no, COALESCE(p.paid_at, p.created_at) AS at, p.amount, p.method,"
                + " COALESCE(p.mpesa_receipt_number, p.reference) AS ref,"
                + " pr.name AS property_name, u.unit_number, i.period_month"
                + " FROM payments p"
                + " JOIN invoices i ON i.id = p.invoice_id"
                + " JOIN leases l ON l.id = i.lease_id"
                + " JOIN units u ON u.id = l.unit_id"
                + " JOIN properties pr ON pr.id = u.property_id"
                + " WHERE l.tenant_id = :tenant AND p.status = 'SUCCESS' AND NOT p.needs_reconciliation"
                + " ORDER BY COALESCE(p.paid_at, p.created_at) DESC, p.id LIMIT :limit")
            .param("tenant", tenantId)
            .param("limit", PAYMENT_LIMIT)
            .query((rs, n) -> new TenantPaymentItem(
                rs.getObject("id", UUID.class),
                receiptNumber(rs.getLong("receipt_no")),
                rs.getObject("at", OffsetDateTime.class).toInstant(),
                rs.getBigDecimal("amount"),
                PaymentMethod.valueOf(rs.getString("method")),
                rs.getString("ref"),
                rs.getString("property_name"),
                rs.getString("unit_number"),
                rs.getObject("period_month", LocalDate.class)))
            .list();
    }

    static String receiptNumber(long number) {
        return String.format("R%06d", number);
    }

    private static String methodLabel(PaymentMethod method) {
        return switch (method) {
            case MPESA -> "M-Pesa";
            case BANK -> "Bank transfer";
            case CASH -> "Cash";
            case CREDIT -> "Credit balance";
            case DEPOSIT -> "Deposit";
            default -> method.name();
        };
    }
}
