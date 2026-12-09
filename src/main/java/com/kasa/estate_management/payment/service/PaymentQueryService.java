package com.kasa.estate_management.payment.service;

import com.kasa.estate_management.common.Page;
import com.kasa.estate_management.common.PagedQuery;
import com.kasa.estate_management.common.Paging;
import com.kasa.estate_management.payment.dto.LedgerDtos.CandidateInvoice;
import com.kasa.estate_management.payment.dto.LedgerDtos.PaymentListItem;
import com.kasa.estate_management.payment.model.PaymentMethod;
import com.kasa.estate_management.payment.model.PaymentStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Read-only payment lists for the finance screens. Every piece of SQL starts with a space. */
@Service
public class PaymentQueryService {

    private static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");

    // An M-Pesa prompt that has had no answer for a quarter of an hour.
    private static final String STUCK =
        "(p.method = 'MPESA' AND p.status = 'PENDING' AND p.created_at < now() - interval '15 minutes')";

    // Needs a person: money that arrived but was not applied, or a prompt with no answer.
    private static final String ATTENTION = "(p.needs_reconciliation OR " + STUCK + ")";

    private static final String SELECT =
        "SELECT p.id, p.created_at, p.paid_at, p.method, p.status, p.amount, p.received_amount, p.reference,"
            + " p.mpesa_receipt_number, p.result_description, p.needs_reconciliation, " + STUCK + " AS stuck,"
            + " p.check_attempts, p.last_checked_at,"
            + " p.reconciled_at, p.reconciliation_note, rb.full_name AS reconciled_by_name,"
            + " i.id AS invoice_id, i.period_month, pr.name AS property_name, u.unit_number,"
            + " t.id AS tenant_id, t.full_name AS tenant_name"
            + " FROM payments p"
            + " JOIN invoices i ON i.id = p.invoice_id"
            + " JOIN leases l ON l.id = i.lease_id"
            + " JOIN units u ON u.id = l.unit_id"
            + " JOIN properties pr ON pr.id = u.property_id"
            + " JOIN tenants t ON t.id = l.tenant_id"
            + " LEFT JOIN users rb ON rb.id = p.reconciled_by"
            + " WHERE 1 = 1";

    private static final RowMapper<PaymentListItem> MAPPER = (rs, rowNum) -> {
        OffsetDateTime paid = rs.getObject("paid_at", OffsetDateTime.class);
        OffsetDateTime checked = rs.getObject("last_checked_at", OffsetDateTime.class);
        OffsetDateTime reconciled = rs.getObject("reconciled_at", OffsetDateTime.class);
        return new PaymentListItem(
            rs.getObject("id", UUID.class),
            rs.getObject("created_at", OffsetDateTime.class).toInstant(),
            paid == null ? null : paid.toInstant(),
            PaymentMethod.valueOf(rs.getString("method")),
            PaymentStatus.valueOf(rs.getString("status")),
            rs.getBigDecimal("amount"),
            rs.getBigDecimal("received_amount"),
            rs.getString("reference"),
            rs.getString("mpesa_receipt_number"),
            rs.getString("result_description"),
            rs.getBoolean("needs_reconciliation"),
            rs.getBoolean("stuck"),
            rs.getInt("check_attempts"),
            checked == null ? null : checked.toInstant(),
            reconciled == null ? null : reconciled.toInstant(),
            rs.getString("reconciled_by_name"),
            rs.getString("reconciliation_note"),
            rs.getObject("invoice_id", UUID.class),
            rs.getObject("period_month", LocalDate.class),
            rs.getString("property_name"),
            rs.getString("unit_number"),
            rs.getObject("tenant_id", UUID.class),
            rs.getString("tenant_name"));
    };

    private final JdbcClient jdbc;

    public PaymentQueryService(DataSource dataSource) {
        this.jdbc = JdbcClient.create(dataSource);
    }

    /** Newest first. Every filter is optional. */
    @Transactional(readOnly = true)
    public Page<PaymentListItem> search(PaymentStatus status, PaymentMethod method, boolean attention, String q,
                                        LocalDate from, LocalDate to, Paging paging) {
        StringBuilder sql = new StringBuilder(SELECT);
        Map<String, Object> params = new HashMap<>();

        if (status != null) {
            sql.append(" AND p.status = :status");
            params.put("status", status.name());
        }
        if (method != null) {
            sql.append(" AND p.method = :method");
            params.put("method", method.name());
        }
        if (attention) {
            sql.append(" AND ").append(ATTENTION);
        }
        if (q != null && !q.isBlank()) {
            sql.append(" AND (lower(t.full_name) LIKE :pattern OR lower(u.unit_number) LIKE :pattern"
                + " OR lower(pr.name) LIKE :pattern OR lower(coalesce(p.reference, '')) LIKE :pattern"
                + " OR lower(coalesce(p.mpesa_receipt_number, '')) LIKE :pattern)");
            params.put("pattern", "%" + q.trim().toLowerCase() + "%");
        }
        if (from != null) {
            sql.append(" AND COALESCE(p.paid_at, p.created_at) >= :from");
            params.put("from", Timestamp.from(from.atStartOfDay(NAIROBI).toInstant()));
        }
        if (to != null) {
            sql.append(" AND COALESCE(p.paid_at, p.created_at) < :to");
            params.put("to", Timestamp.from(to.plusDays(1).atStartOfDay(NAIROBI).toInstant()));
        }

        return PagedQuery.run(jdbc, sql.toString(), params,
            "ORDER BY COALESCE(p.paid_at, p.created_at) DESC, p.id", paging, MAPPER);
    }

    @Transactional(readOnly = true)
    public PaymentListItem get(UUID id) {
        List<PaymentListItem> found = jdbc.sql(SELECT + " AND p.id = :id").param("id", id).query(MAPPER).list();
        if (found.isEmpty()) {
            throw new IllegalArgumentException("Payment not found: " + id);
        }
        return found.get(0);
    }

    @Transactional(readOnly = true)
    public long attentionCount() {
        return jdbc.sql("SELECT count(*) FROM payments p WHERE " + ATTENTION).query(Long.class).single();
    }

    /** Open invoices of the tenant the payment belongs to, oldest first. */
    @Transactional(readOnly = true)
    public List<CandidateInvoice> candidates(UUID paymentId) {
        Long exists = jdbc.sql("SELECT count(*) FROM payments WHERE id = :id").param("id", paymentId)
            .query(Long.class).single();
        if (exists == null || exists == 0) {
            throw new IllegalArgumentException("Payment not found: " + paymentId);
        }

        return jdbc.sql("SELECT i.id, i.period_month, pr.name AS property_name, u.unit_number,"
                + " (i.total_amount - i.amount_paid) AS balance"
                + " FROM invoices i"
                + " JOIN leases l ON l.id = i.lease_id"
                + " JOIN units u ON u.id = l.unit_id"
                + " JOIN properties pr ON pr.id = u.property_id"
                + " WHERE l.tenant_id = (SELECT l2.tenant_id FROM payments p2"
                + " JOIN invoices i2 ON i2.id = p2.invoice_id JOIN leases l2 ON l2.id = i2.lease_id"
                + " WHERE p2.id = :id)"
                + " AND i.total_amount > i.amount_paid"
                + " ORDER BY i.period_month, pr.name, u.unit_number, i.id")
            .param("id", paymentId)
            .query((rs, n) -> new CandidateInvoice(
                rs.getObject("id", UUID.class),
                rs.getObject("period_month", LocalDate.class),
                rs.getString("property_name"),
                rs.getString("unit_number"),
                rs.getBigDecimal("balance")))
            .list();
    }
}
