package com.kasa.estate_management.payment.credit;

import com.kasa.estate_management.audit.model.AuditAction;
import com.kasa.estate_management.audit.service.AuditService;
import com.kasa.estate_management.payment.credit.CreditDtos.CreditEntry;
import com.kasa.estate_management.payment.credit.CreditDtos.CreditHistory;
import com.kasa.estate_management.payment.credit.CreditDtos.CreditHolder;
import com.kasa.estate_management.payment.credit.CreditDtos.CreditState;
import com.kasa.estate_management.payment.model.Payment;
import com.kasa.estate_management.payment.service.PaymentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Money held for a tenant because it had no invoice to go to. The tenant row is locked for every change, so two
 * people (or a person and the hourly job) can never use the same credit twice.
 */
@Service
public class CreditService {

    private static final Logger log = LoggerFactory.getLogger(CreditService.class);

    private record C2bRow(String transId, BigDecimal amount, BigDecimal applied, UUID leaseId, String status) {}

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final PaymentService payments;
    private final AuditService audit;

    public CreditService(DataSource dataSource, PlatformTransactionManager transactionManager,
                         PaymentService payments, AuditService audit) {
        this.jdbc = JdbcClient.create(dataSource);
        this.tx = new TransactionTemplate(transactionManager);
        this.payments = payments;
        this.audit = audit;
    }

    // ------------------------------------------------------------------ reading

    @Transactional(readOnly = true)
    public BigDecimal balance(UUID tenantId) {
        return jdbc.sql("SELECT COALESCE(SUM(amount), 0) FROM tenant_credit_entries WHERE tenant_id = :t")
            .param("t", tenantId)
            .query(BigDecimal.class)
            .single();
    }

    /** Tenants who hold credit now, with how many unpaid invoices it could go to. */
    @Transactional(readOnly = true)
    public List<CreditHolder> holders() {
        return jdbc.sql("SELECT t.id, t.full_name, SUM(e.amount) AS balance, MAX(e.created_at) AS last_entry,"
                + " (SELECT count(*) FROM invoices i JOIN leases l ON l.id = i.lease_id"
                + " WHERE l.tenant_id = t.id AND i.total_amount > i.amount_paid) AS open_invoices"
                + " FROM tenants t JOIN tenant_credit_entries e ON e.tenant_id = t.id"
                + " GROUP BY t.id, t.full_name HAVING SUM(e.amount) > 0 ORDER BY t.full_name, t.id")
            .query((rs, n) -> new CreditHolder(
                rs.getObject("id", UUID.class),
                rs.getString("full_name"),
                rs.getBigDecimal("balance"),
                rs.getLong("open_invoices"),
                rs.getObject("last_entry", OffsetDateTime.class).toInstant()))
            .list();
    }

    @Transactional(readOnly = true)
    public CreditHistory history(UUID tenantId) {
        String name = tenantName(tenantId);
        List<CreditEntry> entries = jdbc.sql("SELECT e.id, e.kind, e.amount, e.note, e.created_at,"
                + " u.full_name AS by_name, i.period_month"
                + " FROM tenant_credit_entries e"
                + " LEFT JOIN users u ON u.id = e.created_by"
                + " LEFT JOIN invoices i ON i.id = e.invoice_id"
                + " WHERE e.tenant_id = :t ORDER BY e.created_at DESC, e.id LIMIT 200")
            .param("t", tenantId)
            .query((rs, n) -> new CreditEntry(
                rs.getObject("id", UUID.class),
                rs.getString("kind"),
                rs.getBigDecimal("amount"),
                rs.getString("note"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                rs.getString("by_name"),
                rs.getObject("period_month", LocalDate.class)))
            .list();
        return new CreditHistory(tenantId, name, balance(tenantId), entries);
    }

    // ------------------------------------------------------------------ putting money in

    /**
     * Staff decision: the unapplied part of a Paybill payment belongs to this tenant as credit. A payment that was
     * matched to a tenancy can only go to that tenant; one that was not matched needs a tenant and a note.
     */
    public CreditState holdFromC2b(UUID actorId, UUID c2bId, UUID chosenTenantId, String note) {
        return tx.execute(status -> {
            C2bRow row = jdbc.sql("SELECT trans_id, amount, applied_amount, lease_id, status FROM c2b_transactions"
                    + " WHERE id = :id FOR UPDATE")
                .param("id", c2bId)
                .query((rs, n) -> new C2bRow(rs.getString("trans_id"), rs.getBigDecimal("amount"),
                    rs.getBigDecimal("applied_amount"), rs.getObject("lease_id", UUID.class), rs.getString("status")))
                .optional()
                .orElseThrow(() -> new IllegalArgumentException("Paybill payment not found: " + c2bId));
            if (!"PARTIAL".equals(row.status()) && !"UNMATCHED".equals(row.status())) {
                throw new IllegalArgumentException("This payment has already been dealt with");
            }

            String cleaned = cleanNote(note);
            UUID tenantId;
            if (row.leaseId() != null) {
                tenantId = jdbc.sql("SELECT tenant_id FROM leases WHERE id = :id")
                    .param("id", row.leaseId())
                    .query((rs, n) -> rs.getObject(1, UUID.class))
                    .single();
                if (chosenTenantId != null && !chosenTenantId.equals(tenantId)) {
                    throw new IllegalArgumentException("Choose the same tenant as this payment");
                }
            } else {
                if (chosenTenantId == null) {
                    throw new IllegalArgumentException("Choose the tenant this money belongs to");
                }
                if (cleaned == null) {
                    throw new IllegalArgumentException(
                        "A note is required when the payment was not matched automatically: say how you know whose money it is");
                }
                tenantId = chosenTenantId;
            }

            lockTenant(tenantId);
            BigDecimal unapplied = row.amount().subtract(row.applied());
            insertEntry(tenantId, unapplied, "OVERPAYMENT", c2bId, null, null, cleaned, actorId);

            jdbc.sql("UPDATE c2b_transactions SET applied_amount = amount, status = 'RESOLVED', payer_name = NULL,"
                    + " resolved_at = now(), resolved_by = :actor,"
                    + " note = COALESCE(CAST(:note AS varchar), 'Held as credit for the tenant') WHERE id = :id")
                .param("actor", actorId)
                .param("note", cleaned)
                .param("id", c2bId)
                .update();

            audit.record(AuditAction.CREDIT_ADDED, "TENANT", tenantId,
                "Held " + unapplied.toPlainString() + " of Paybill/Till payment " + row.transId() + " as credit");

            BigDecimal applied = applyLocked(tenantId);
            return state(tenantId, applied);
        });
    }

    // ------------------------------------------------------------------ using it

    /** Pays the tenant's unpaid invoices, oldest first, from their credit. Returns how much was used. */
    public CreditState applyNow(UUID tenantId) {
        return tx.execute(status -> {
            lockTenant(tenantId);
            return state(tenantId, applyLocked(tenantId));
        });
    }

    /** Used by the hourly job: every tenant who holds credit and has something unpaid. Returns how many were helped. */
    public int applyAll() {
        List<UUID> tenants = jdbc.sql("SELECT e.tenant_id FROM tenant_credit_entries e GROUP BY e.tenant_id"
                + " HAVING SUM(e.amount) > 0 AND EXISTS (SELECT 1 FROM invoices i JOIN leases l ON l.id = i.lease_id"
                + " WHERE l.tenant_id = e.tenant_id AND i.total_amount > i.amount_paid)")
            .query((rs, n) -> rs.getObject(1, UUID.class))
            .list();

        int helped = 0;
        for (UUID tenantId : tenants) {
            try {
                if (applyNow(tenantId).applied().signum() > 0) {
                    helped++;
                }
            } catch (RuntimeException e) {
                log.error("Could not apply credit for tenant {}", tenantId, e);
            }
        }
        return helped;
    }

    /** The tenant row must already be locked. */
    private BigDecimal applyLocked(UUID tenantId) {
        BigDecimal credit = balance(tenantId);
        if (credit.signum() <= 0) {
            return BigDecimal.ZERO;
        }

        List<UUID> open = jdbc.sql("SELECT i.id FROM invoices i JOIN leases l ON l.id = i.lease_id"
                + " WHERE l.tenant_id = :t AND i.total_amount > i.amount_paid ORDER BY i.period_month, i.id")
            .param("t", tenantId)
            .query((rs, n) -> rs.getObject(1, UUID.class))
            .list();

        BigDecimal applied = BigDecimal.ZERO;
        for (UUID invoiceId : open) {
            if (credit.signum() <= 0) {
                break;
            }
            Payment payment = payments.applyCreditPayment(invoiceId, credit);
            if (payment == null) {
                continue;
            }
            insertEntry(tenantId, payment.getAmount().negate(), "APPLIED", null, payment.getId(), invoiceId, null, null);
            credit = credit.subtract(payment.getAmount());
            applied = applied.add(payment.getAmount());
        }

        if (applied.signum() > 0) {
            audit.record(AuditAction.CREDIT_APPLIED, "TENANT", tenantId,
                "Applied " + applied.toPlainString() + " of the tenant's credit to unpaid invoices");
        }
        return applied;
    }

    // ------------------------------------------------------------------ paying it back

    /** Records that credit was paid back to the tenant outside the system. Never more than the balance. */
    public CreditState refund(UUID actorId, UUID tenantId, BigDecimal amount, String note) {
        String cleaned = cleanNote(note);
        if (cleaned == null) {
            throw new IllegalArgumentException("A note is required: say how and when the refund was paid");
        }
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("The refund must be more than zero");
        }

        return tx.execute(status -> {
            lockTenant(tenantId);
            BigDecimal balance = balance(tenantId);
            if (amount.compareTo(balance) > 0) {
                throw new IllegalArgumentException(
                    "Refund of " + amount.toPlainString() + " exceeds the credit balance of " + balance.toPlainString());
            }
            insertEntry(tenantId, amount.negate(), "REFUNDED", null, null, null, cleaned, actorId);
            audit.record(AuditAction.CREDIT_REFUNDED, "TENANT", tenantId,
                "Recorded a refund of " + amount.toPlainString() + " from the tenant's credit balance");
            return state(tenantId, BigDecimal.ZERO);
        });
    }

    // ------------------------------------------------------------------ small helpers

    private void lockTenant(UUID tenantId) {
        jdbc.sql("SELECT id FROM tenants WHERE id = :id FOR UPDATE")
            .param("id", tenantId)
            .query((rs, n) -> rs.getObject(1, UUID.class))
            .optional()
            .orElseThrow(() -> new IllegalArgumentException("Tenant not found: " + tenantId));
    }

    private void insertEntry(UUID tenantId, BigDecimal amount, String kind, UUID c2bId, UUID paymentId,
                             UUID invoiceId, String note, UUID createdBy) {
        jdbc.sql("INSERT INTO tenant_credit_entries (tenant_id, amount, kind, source_c2b_id, source_payment_id,"
                + " invoice_id, note, created_by) VALUES (:tenant, :amount, :kind, CAST(:c2b AS uuid),"
                + " CAST(:payment AS uuid), CAST(:invoice AS uuid), CAST(:note AS varchar), CAST(:by AS uuid))")
            .param("tenant", tenantId)
            .param("amount", amount)
            .param("kind", kind)
            .param("c2b", c2bId)
            .param("payment", paymentId)
            .param("invoice", invoiceId)
            .param("note", note)
            .param("by", createdBy)
            .update();
    }

    private CreditState state(UUID tenantId, BigDecimal applied) {
        return new CreditState(tenantId, tenantName(tenantId), balance(tenantId), applied);
    }

    private String tenantName(UUID tenantId) {
        return jdbc.sql("SELECT full_name FROM tenants WHERE id = :id")
            .param("id", tenantId)
            .query(String.class)
            .optional()
            .orElseThrow(() -> new IllegalArgumentException("Tenant not found: " + tenantId));
    }

    private static String cleanNote(String note) {
        if (note == null) {
            return null;
        }
        String cleaned = note.replaceAll("[\\p{Cntrl}&&[^\\n\\r]]", "").trim();
        if (cleaned.isEmpty()) {
            return null;
        }
        return cleaned.length() > 500 ? cleaned.substring(0, 500) : cleaned;
    }
}
