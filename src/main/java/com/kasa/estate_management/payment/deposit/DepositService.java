package com.kasa.estate_management.payment.deposit;

import com.kasa.estate_management.audit.model.AuditAction;
import com.kasa.estate_management.audit.service.AuditService;
import com.kasa.estate_management.common.Page;
import com.kasa.estate_management.common.PagedQuery;
import com.kasa.estate_management.common.Paging;
import com.kasa.estate_management.payment.deposit.DepositDtos.DepositEntry;
import com.kasa.estate_management.payment.deposit.DepositDtos.DepositListItem;
import com.kasa.estate_management.payment.deposit.DepositDtos.DepositState;
import com.kasa.estate_management.payment.deposit.DepositDtos.DepositStatement;
import com.kasa.estate_management.payment.model.Payment;
import com.kasa.estate_management.payment.service.PaymentService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What happened to each lease's deposit. The lease row is locked for every change, so two people can never use
 * the same money twice. Every piece of SQL here starts with a space.
 */
@Service
public class DepositService {

    public enum DepositView { ALL, TO_REFUND, MISSING }

    private static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");
    private static final Set<String> CATEGORIES = Set.of("DAMAGE", "CLEANING", "KEYS", "OTHER");

    private static final String HELD =
        "(SELECT COALESCE(SUM(e.amount), 0) FROM lease_deposit_entries e WHERE e.lease_id = l.id)";
    private static final String RECEIVED =
        "(SELECT COALESCE(SUM(e.amount), 0) FROM lease_deposit_entries e WHERE e.lease_id = l.id AND e.kind = 'RECEIVED')";
    private static final String HAS_DEPOSIT =
        "(l.deposit_amount > 0 OR EXISTS (SELECT 1 FROM lease_deposit_entries x WHERE x.lease_id = l.id))";

    private static final String SELECT =
        "SELECT l.id, l.status, l.start_date, l.end_date, l.deposit_amount, " + HELD + " AS held, "
            + RECEIVED + " AS received, pr.name AS property_name, u.unit_number,"
            + " t.id AS tenant_id, t.full_name AS tenant_name"
            + " FROM leases l"
            + " JOIN units u ON u.id = l.unit_id"
            + " JOIN properties pr ON pr.id = u.property_id"
            + " JOIN tenants t ON t.id = l.tenant_id"
            + " WHERE 1 = 1";

    private static final RowMapper<DepositListItem> LIST_MAPPER = (rs, rowNum) -> new DepositListItem(
        rs.getObject("id", UUID.class),
        rs.getObject("tenant_id", UUID.class),
        rs.getString("tenant_name"),
        rs.getString("property_name"),
        rs.getString("unit_number"),
        rs.getString("status"),
        rs.getObject("start_date", LocalDate.class),
        rs.getObject("end_date", LocalDate.class),
        rs.getBigDecimal("deposit_amount"),
        rs.getBigDecimal("received"),
        rs.getBigDecimal("held"));

    private record LeaseRow(String status, BigDecimal expected) {}

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final PaymentService payments;
    private final AuditService audit;
    private final String companyName;
    private final String companyContact;

    public DepositService(DataSource dataSource, PlatformTransactionManager transactionManager,
                          PaymentService payments, AuditService audit,
                          @Value("${app.company-name:Kasa Estate}") String companyName,
                          @Value("${app.company-contact:}") String companyContact) {
        this.jdbc = JdbcClient.create(dataSource);
        this.tx = new TransactionTemplate(transactionManager);
        this.payments = payments;
        this.audit = audit;
        this.companyName = companyName;
        this.companyContact = companyContact == null ? "" : companyContact.trim();
    }

    // ------------------------------------------------------------------ reading

    /** Newest tenants first by name. TO_REFUND: lease ended and money still held. MISSING: active, not fully received. */
    @Transactional(readOnly = true)
    public Page<DepositListItem> search(DepositView view, String q, Paging paging) {
        StringBuilder sql = new StringBuilder(SELECT);
        Map<String, Object> params = new HashMap<>();
        sql.append(" AND ").append(HAS_DEPOSIT);

        if (view == DepositView.TO_REFUND) {
            sql.append(" AND l.status <> 'ACTIVE' AND ").append(HELD).append(" > 0");
        } else if (view == DepositView.MISSING) {
            sql.append(" AND l.status = 'ACTIVE' AND ").append(RECEIVED).append(" < l.deposit_amount");
        }
        if (q != null && !q.isBlank()) {
            sql.append(" AND (lower(t.full_name) LIKE :pattern OR lower(u.unit_number) LIKE :pattern"
                + " OR lower(pr.name) LIKE :pattern)");
            params.put("pattern", "%" + q.trim().toLowerCase() + "%");
        }

        return PagedQuery.run(jdbc, sql.toString(), params,
            "ORDER BY t.full_name, pr.name, u.unit_number, l.id", paging, LIST_MAPPER);
    }

    /** Ended leases that still hold money, which someone has to settle. */
    @Transactional(readOnly = true)
    public long toSettleCount() {
        return jdbc.sql("SELECT count(*) FROM leases l WHERE l.status <> 'ACTIVE' AND " + HELD + " > 0")
            .query(Long.class).single();
    }

    @Transactional(readOnly = true)
    public List<DepositListItem> forTenant(UUID tenantId) {
        return jdbc.sql(SELECT + " AND t.id = :tenant AND " + HAS_DEPOSIT + " ORDER BY l.start_date DESC, l.id")
            .param("tenant", tenantId)
            .query(LIST_MAPPER)
            .list();
    }

    /**
     * The deposit statement of one lease. With onlyTenantId set (a tenant asking), another tenant's lease and a
     * lease that does not exist give exactly the same answer, and staff names are left out.
     */
    @Transactional(readOnly = true)
    public DepositStatement statement(UUID leaseId, UUID onlyTenantId) {
        List<DepositListItem> found = jdbc.sql(SELECT + " AND l.id = :id").param("id", leaseId).query(LIST_MAPPER).list();
        if (found.isEmpty() || (onlyTenantId != null && !onlyTenantId.equals(found.get(0).tenantId()))) {
            throw new IllegalArgumentException("Lease not found: " + leaseId);
        }
        DepositListItem head = found.get(0);
        boolean forStaff = onlyTenantId == null;

        List<DepositEntry> entries = jdbc.sql("SELECT e.id, e.kind, e.category, e.amount, e.note, e.created_at,"
                + " u.full_name AS by_name, i.period_month"
                + " FROM lease_deposit_entries e"
                + " LEFT JOIN users u ON u.id = e.created_by"
                + " LEFT JOIN invoices i ON i.id = e.invoice_id"
                + " WHERE e.lease_id = :id ORDER BY e.created_at DESC, e.id")
            .param("id", leaseId)
            .query((rs, n) -> new DepositEntry(
                rs.getObject("id", UUID.class),
                rs.getString("kind"),
                rs.getString("category"),
                rs.getBigDecimal("amount"),
                rs.getString("note"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                forStaff ? rs.getString("by_name") : null,
                rs.getObject("period_month", LocalDate.class)))
            .list();

        BigDecimal unpaid = jdbc.sql("SELECT COALESCE(SUM(total_amount - amount_paid), 0) FROM invoices"
                + " WHERE lease_id = :id AND total_amount > amount_paid")
            .param("id", leaseId)
            .query(BigDecimal.class)
            .single();

        return new DepositStatement(leaseId, head.tenantName(), head.propertyName(), head.unitNumber(),
            head.leaseStatus(), head.startDate(), head.endDate(), head.expected(), head.received(), head.held(),
            unpaid, entries, LocalDate.now(NAIROBI), companyName, companyContact);
    }

    // ------------------------------------------------------------------ money in

    /** Records deposit money received, in parts if need be, never beyond what the lease asks for. */
    public DepositState receive(UUID actorId, UUID leaseId, BigDecimal amount, String note) {
        String cleaned = cleanNote(note);
        if (cleaned == null) {
            throw new IllegalArgumentException("A note is required: say how the deposit was paid");
        }
        requirePositive(amount);

        return tx.execute(status -> {
            LeaseRow lease = lockLease(leaseId);
            BigDecimal received = received(leaseId);
            BigDecimal room = lease.expected().subtract(received).max(BigDecimal.ZERO);
            if (amount.compareTo(room) > 0) {
                throw new IllegalArgumentException("The deposit for this lease is " + lease.expected().toPlainString()
                    + " and " + received.toPlainString() + " has been received, so at most " + room.toPlainString()
                    + " more can be recorded");
            }
            insertEntry(leaseId, amount, "RECEIVED", null, null, null, cleaned, actorId);
            audit.record(AuditAction.DEPOSIT_RECEIVED, "LEASE", leaseId,
                "Recorded a deposit payment of " + amount.toPlainString());
            return state(leaseId, BigDecimal.ZERO);
        });
    }

    // ------------------------------------------------------------------ money out (only after the lease has ended)

    /** Money the landlord keeps, for a stated reason. */
    public DepositState deduct(UUID actorId, UUID leaseId, BigDecimal amount, String category, String note) {
        String reason = category == null ? "" : category.trim().toUpperCase();
        if (!CATEGORIES.contains(reason)) {
            throw new IllegalArgumentException("Choose a reason: DAMAGE, CLEANING, KEYS or OTHER");
        }
        String cleaned = cleanNote(note);
        if (cleaned == null) {
            throw new IllegalArgumentException("A note is required: say what the deduction is for");
        }
        requirePositive(amount);

        return tx.execute(status -> {
            requireEnded(lockLease(leaseId));
            requireWithinHeld(leaseId, amount);
            insertEntry(leaseId, amount.negate(), "DEDUCTION", reason, null, null, cleaned, actorId);
            audit.record(AuditAction.DEPOSIT_DEDUCTED, "LEASE", leaseId,
                "Deducted " + amount.toPlainString() + " from the deposit (" + reason + ")");
            return state(leaseId, BigDecimal.ZERO);
        });
    }

    /** Pays this lease's unpaid invoices from the deposit, oldest first. Amount left out: as much as is needed. */
    public DepositState applyToInvoices(UUID actorId, UUID leaseId, BigDecimal amount) {
        if (amount != null) {
            requirePositive(amount);
        }
        return tx.execute(status -> {
            requireEnded(lockLease(leaseId));
            BigDecimal held = held(leaseId);
            if (held.signum() <= 0) {
                throw new IllegalArgumentException("There is no deposit held for this lease");
            }
            BigDecimal limit = amount == null ? held : amount;
            if (limit.compareTo(held) > 0) {
                throw new IllegalArgumentException(
                    "Amount of " + limit.toPlainString() + " exceeds the deposit held of " + held.toPlainString());
            }

            List<UUID> open = jdbc.sql("SELECT id FROM invoices WHERE lease_id = :lease AND total_amount > amount_paid"
                    + " ORDER BY period_month, id")
                .param("lease", leaseId)
                .query((rs, n) -> rs.getObject(1, UUID.class))
                .list();

            BigDecimal remaining = limit;
            BigDecimal applied = BigDecimal.ZERO;
            for (UUID invoiceId : open) {
                if (remaining.signum() <= 0) {
                    break;
                }
                Payment payment = payments.applyDepositPayment(invoiceId, remaining);
                if (payment == null) {
                    continue;
                }
                insertEntry(leaseId, payment.getAmount().negate(), "APPLIED", null, invoiceId, payment.getId(), null, actorId);
                remaining = remaining.subtract(payment.getAmount());
                applied = applied.add(payment.getAmount());
            }
            if (applied.signum() == 0) {
                throw new IllegalArgumentException("This lease has no unpaid invoices to apply the deposit to");
            }

            audit.record(AuditAction.DEPOSIT_APPLIED, "LEASE", leaseId,
                "Applied " + applied.toPlainString() + " of the deposit to unpaid invoices");
            return state(leaseId, applied);
        });
    }

    /** Records that money was paid back to the tenant outside the system. */
    public DepositState refund(UUID actorId, UUID leaseId, BigDecimal amount, String note) {
        String cleaned = cleanNote(note);
        if (cleaned == null) {
            throw new IllegalArgumentException("A note is required: say how and when the refund was paid");
        }
        requirePositive(amount);

        return tx.execute(status -> {
            requireEnded(lockLease(leaseId));
            requireWithinHeld(leaseId, amount);
            insertEntry(leaseId, amount.negate(), "REFUNDED", null, null, null, cleaned, actorId);
            audit.record(AuditAction.DEPOSIT_REFUNDED, "LEASE", leaseId,
                "Recorded a deposit refund of " + amount.toPlainString());
            return state(leaseId, BigDecimal.ZERO);
        });
    }

    // ------------------------------------------------------------------ small helpers

    private LeaseRow lockLease(UUID leaseId) {
        return jdbc.sql("SELECT status, deposit_amount FROM leases WHERE id = :id FOR UPDATE")
            .param("id", leaseId)
            .query((rs, n) -> new LeaseRow(rs.getString("status"), rs.getBigDecimal("deposit_amount")))
            .optional()
            .orElseThrow(() -> new IllegalArgumentException("Lease not found: " + leaseId));
    }

    private static void requireEnded(LeaseRow lease) {
        if ("ACTIVE".equals(lease.status())) {
            throw new IllegalArgumentException(
                "The lease is still active. The deposit can only be used or refunded after the lease has ended");
        }
    }

    private void requireWithinHeld(UUID leaseId, BigDecimal amount) {
        BigDecimal held = held(leaseId);
        if (amount.compareTo(held) > 0) {
            throw new IllegalArgumentException(
                "Amount of " + amount.toPlainString() + " exceeds the deposit held of " + held.toPlainString());
        }
    }

    private static void requirePositive(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("The amount must be more than zero");
        }
    }

    private BigDecimal held(UUID leaseId) {
        return jdbc.sql("SELECT COALESCE(SUM(amount), 0) FROM lease_deposit_entries WHERE lease_id = :id")
            .param("id", leaseId).query(BigDecimal.class).single();
    }

    private BigDecimal received(UUID leaseId) {
        return jdbc.sql("SELECT COALESCE(SUM(amount), 0) FROM lease_deposit_entries WHERE lease_id = :id AND kind = 'RECEIVED'")
            .param("id", leaseId).query(BigDecimal.class).single();
    }

    private DepositState state(UUID leaseId, BigDecimal applied) {
        BigDecimal expected = jdbc.sql("SELECT deposit_amount FROM leases WHERE id = :id").param("id", leaseId)
            .query(BigDecimal.class).single();
        return new DepositState(leaseId, expected, received(leaseId), held(leaseId), applied);
    }

    private void insertEntry(UUID leaseId, BigDecimal amount, String kind, String category, UUID invoiceId,
                             UUID paymentId, String note, UUID createdBy) {
        jdbc.sql("INSERT INTO lease_deposit_entries (lease_id, amount, kind, category, invoice_id, payment_id, note,"
                + " created_by) VALUES (:lease, :amount, :kind, CAST(:category AS varchar), CAST(:invoice AS uuid),"
                + " CAST(:payment AS uuid), CAST(:note AS varchar), CAST(:by AS uuid))")
            .param("lease", leaseId)
            .param("amount", amount)
            .param("kind", kind)
            .param("category", category)
            .param("invoice", invoiceId)
            .param("payment", paymentId)
            .param("note", note)
            .param("by", createdBy)
            .update();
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
