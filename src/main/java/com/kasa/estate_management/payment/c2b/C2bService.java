package com.kasa.estate_management.payment.c2b;

import com.kasa.estate_management.audit.model.AuditAction;
import com.kasa.estate_management.audit.service.AuditService;
import com.kasa.estate_management.auth.model.User;
import com.kasa.estate_management.common.Page;
import com.kasa.estate_management.common.PagedQuery;
import com.kasa.estate_management.common.Paging;
import com.kasa.estate_management.payment.c2b.C2bDtos.C2bItem;
import com.kasa.estate_management.payment.dto.LedgerDtos.CandidateInvoice;
import com.kasa.estate_management.payment.model.Payment;
import com.kasa.estate_management.payment.service.PaymentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Money sent to the Paybill or Till on its own, without a prompt. Every confirmation is stored first, then
 * processed, so a failure in between leaves it waiting to be retried, never lost.
 */
@Service
public class C2bService {

    public enum C2bStatus { RECEIVED, APPLIED, PARTIAL, UNMATCHED, RESOLVED }

    private static final Logger log = LoggerFactory.getLogger(C2bService.class);
    private static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");
    private static final DateTimeFormatter TRANS_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final Pattern HASH = Pattern.compile("[0-9a-fA-F]{64}");

    private record Inbox(String transId, BigDecimal amount, String billRef, String msisdn, String status) {}
    private record Match(UUID leaseId, String note) {}
    private record OpenRow(String transId, BigDecimal amount, BigDecimal applied, UUID leaseId) {}
    private record ActiveTenancy(UUID tenantId, UUID leaseId, String phone) {}

    private static final String SELECT =
        "SELECT c.id, c.trans_id, c.received_at, c.trans_time, c.amount, c.applied_amount, c.bill_ref,"
            + " c.payer_name, c.status, c.note, c.resolved_at, rb.full_name AS resolved_by_name,"
            + " t.id AS tenant_id, t.full_name AS tenant_name, pr.name || ' / ' || u.unit_number AS unit_label"
            + " FROM c2b_transactions c"
            + " LEFT JOIN leases l ON l.id = c.lease_id"
            + " LEFT JOIN units u ON u.id = l.unit_id"
            + " LEFT JOIN properties pr ON pr.id = u.property_id"
            + " LEFT JOIN tenants t ON t.id = l.tenant_id"
            + " LEFT JOIN users rb ON rb.id = c.resolved_by"
            + " WHERE 1 = 1";

    private static final RowMapper<C2bItem> MAPPER = (rs, rowNum) -> {
        OffsetDateTime time = rs.getObject("trans_time", OffsetDateTime.class);
        OffsetDateTime resolved = rs.getObject("resolved_at", OffsetDateTime.class);
        BigDecimal amount = rs.getBigDecimal("amount");
        BigDecimal applied = rs.getBigDecimal("applied_amount");
        return new C2bItem(
            rs.getObject("id", UUID.class),
            rs.getString("trans_id"),
            rs.getObject("received_at", OffsetDateTime.class).toInstant(),
            time == null ? null : time.toInstant(),
            amount,
            applied,
            amount.subtract(applied),
            rs.getString("bill_ref"),
            rs.getString("payer_name"),
            rs.getString("status"),
            rs.getString("note"),
            rs.getObject("tenant_id", UUID.class),
            rs.getString("tenant_name"),
            rs.getString("unit_label"),
            resolved == null ? null : resolved.toInstant(),
            rs.getString("resolved_by_name"));
    };

    private final JdbcClient jdbc;
    private final TransactionTemplate required;
    private final TransactionTemplate requiresNew;
    private final PaymentService payments;
    private final AuditService audit;
    private final String expectedShortcode;

    public C2bService(DataSource dataSource, PlatformTransactionManager transactionManager,
                      PaymentService payments, AuditService audit,
                      @Value("${mpesa.c2b-shortcode:}") String expectedShortcode) {
        this.jdbc = JdbcClient.create(dataSource);
        this.required = new TransactionTemplate(transactionManager);
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.payments = payments;
        this.audit = audit;
        this.expectedShortcode = expectedShortcode == null ? "" : expectedShortcode.trim();
    }

    // ------------------------------------------------------------------ receiving

    /** Stores a confirmation from Safaricom, then tries to apply it. Throws only if the message itself is unusable. */
    public void accept(Map<String, Object> body) {
        String transId = clean(text(body.get("TransID")), 40);
        if (transId == null) {
            throw new IllegalArgumentException("TransID is missing");
        }
        BigDecimal amount = parseAmount(body.get("TransAmount"));
        String shortcode = clean(text(body.get("BusinessShortCode")), 20);
        if (!expectedShortcode.isEmpty() && shortcode != null && !expectedShortcode.equals(shortcode)) {
            log.warn("Ignoring Paybill/Till payment {} sent to shortcode {} (expected {})", transId, shortcode, expectedShortcode);
            return;
        }

        String type = clean(text(body.get("TransactionType")), 30);
        String billRef = clean(text(body.get("BillRefNumber")), 100);
        String msisdn = clean(text(body.get("MSISDN")), 100);
        String name = clean(joinNames(text(body.get("FirstName")), text(body.get("MiddleName")), text(body.get("LastName"))), 150);
        Timestamp time = parseTime(text(body.get("TransTime")));

        UUID id = requiresNew.execute(status -> jdbc.sql(
                "INSERT INTO c2b_transactions (trans_id, trans_type, shortcode, amount, bill_ref, msisdn, payer_name,"
                    + " trans_time, status) VALUES (:trans, CAST(:type AS varchar), CAST(:shortcode AS varchar), :amount,"
                    + " CAST(:ref AS varchar), CAST(:msisdn AS varchar), CAST(:name AS varchar),"
                    + " CAST(:time AS timestamptz), 'RECEIVED')"
                    + " ON CONFLICT (trans_id) DO NOTHING RETURNING id")
            .param("trans", transId)
            .param("type", type)
            .param("shortcode", shortcode)
            .param("amount", amount)
            .param("ref", billRef)
            .param("msisdn", msisdn)
            .param("name", name)
            .param("time", time)
            .query((rs, n) -> rs.getObject(1, UUID.class))
            .optional()
            .orElse(null));

        if (id == null) {
            log.info("Paybill/Till payment {} was already received", transId);
            return;
        }
        try {
            process(id);
        } catch (RuntimeException e) {
            log.error("Could not process Paybill/Till payment {} yet; it stays stored and will be retried", transId, e);
        }
    }

    /** What Safaricom is told when it asks "should this payment be allowed?" before taking the money. */
    public Map<String, String> validate(Map<String, Object> body) {
        String ref = PaymentCodes.normalize(text(body.get("BillRefNumber")));
        if (ref != null && (!PaymentCodes.isValid(ref) || leaseByCode(ref) == null)) {
            return Map.of("ResultCode", "C2B00012", "ResultDesc", "Rejected: invalid account number");
        }
        return Map.of("ResultCode", "0", "ResultDesc", "Accepted");
    }

    public void process(UUID id) {
        required.executeWithoutResult(status -> processLocked(id));
    }

    /** Tries again with confirmations that were stored but not processed (for example after a crash). */
    public int retryReceived() {
        List<UUID> stuck = jdbc.sql("SELECT id FROM c2b_transactions WHERE status = 'RECEIVED'"
                + " AND received_at < now() - interval '2 minutes' ORDER BY received_at LIMIT 50")
            .query((rs, n) -> rs.getObject(1, UUID.class))
            .list();
        int done = 0;
        for (UUID id : stuck) {
            try {
                process(id);
                done++;
            } catch (RuntimeException e) {
                log.error("Retry of Paybill/Till payment {} failed", id, e);
            }
        }
        return done;
    }

    private void processLocked(UUID id) {
        Inbox row = jdbc.sql("SELECT trans_id, amount, bill_ref, msisdn, status FROM c2b_transactions"
                + " WHERE id = :id FOR UPDATE")
            .param("id", id)
            .query((rs, n) -> new Inbox(rs.getString("trans_id"), rs.getBigDecimal("amount"),
                rs.getString("bill_ref"), rs.getString("msisdn"), rs.getString("status")))
            .optional()
            .orElse(null);
        if (row == null || !"RECEIVED".equals(row.status())) {
            return;
        }

        Match match = match(row);
        BigDecimal remaining = row.amount();
        BigDecimal applied = BigDecimal.ZERO;
        String note = match.note();

        if (match.leaseId() != null) {
            List<UUID> open = jdbc.sql("SELECT id FROM invoices WHERE lease_id = :lease AND total_amount > amount_paid"
                    + " ORDER BY period_month, id")
                .param("lease", match.leaseId())
                .query((rs, n) -> rs.getObject(1, UUID.class))
                .list();
            for (UUID invoiceId : open) {
                if (remaining.signum() <= 0) {
                    break;
                }
                Payment payment = payments.applyExternalPayment(invoiceId, remaining, "C2B " + row.transId(), false);
                if (payment != null) {
                    remaining = remaining.subtract(payment.getAmount());
                    applied = applied.add(payment.getAmount());
                }
            }
            if (applied.signum() == 0) {
                note = "This tenancy has no open invoice to apply the payment to";
            } else if (remaining.signum() > 0) {
                note = "More was paid than the tenancy owed; " + remaining.toPlainString() + " is not applied";
            }
        }

        String status = applied.signum() == 0 ? "UNMATCHED" : (remaining.signum() > 0 ? "PARTIAL" : "APPLIED");
        jdbc.sql("UPDATE c2b_transactions SET status = :status, lease_id = :lease, applied_amount = :applied,"
                + " note = CAST(:note AS varchar),"
                + " payer_name = CASE WHEN :clearName THEN NULL ELSE payer_name END WHERE id = :id")
            .param("status", status)
            .param("lease", match.leaseId())
            .param("applied", applied)
            .param("note", note)
            .param("clearName", "APPLIED".equals(status))
            .param("id", id)
            .update();

        if (!"APPLIED".equals(status)) {
            audit.record(AuditAction.C2B_PAYMENT_UNMATCHED, "C2B_TRANSACTION", id,
                "Paybill/Till payment " + row.transId() + " of " + row.amount().toPlainString()
                    + " needs matching: " + note);
        }
    }

    // ------------------------------------------------------------------ matching

    private Match match(Inbox row) {
        String ref = PaymentCodes.normalize(row.billRef());
        if (ref != null) {
            if (!PaymentCodes.isValid(ref)) {
                return new Match(null, "The account number typed does not look like a payment code (possibly a typing mistake)");
            }
            UUID lease = leaseByCode(ref);
            return lease == null ? new Match(null, "No tenancy has this payment code") : new Match(lease, null);
        }
        return matchByPhone(row.msisdn());
    }

    private UUID leaseByCode(String code) {
        return jdbc.sql("SELECT id FROM leases WHERE payment_code = :code")
            .param("code", code)
            .query((rs, n) -> rs.getObject(1, UUID.class))
            .optional()
            .orElse(null);
    }

    /** Till payments have no account number, so the payer's phone is the only clue. Never guessed when unclear. */
    private Match matchByPhone(String msisdn) {
        String raw = msisdn == null ? "" : msisdn.trim();
        if (raw.isEmpty()) {
            return new Match(null, "No account number and no phone number came with the payment");
        }
        boolean hashed = HASH.matcher(raw).matches();
        String plain = hashed ? null : KenyanPhones.normalize(raw);
        if (!hashed && plain == null) {
            return new Match(null, "No account number, and the payer's phone number is hidden, so the tenant cannot be identified");
        }

        List<ActiveTenancy> all = jdbc.sql("SELECT t.id AS tenant_id, l.id AS lease_id, t.phone_number"
                + " FROM tenants t JOIN leases l ON l.tenant_id = t.id WHERE l.status = 'ACTIVE'")
            .query((rs, n) -> new ActiveTenancy(rs.getObject("tenant_id", UUID.class),
                rs.getObject("lease_id", UUID.class), rs.getString("phone_number")))
            .list();

        Set<UUID> tenants = new LinkedHashSet<>();
        List<UUID> leases = new ArrayList<>();
        for (ActiveTenancy tenancy : all) {
            String normalized = KenyanPhones.normalize(tenancy.phone());
            if (normalized == null) {
                continue;
            }
            boolean same = hashed ? sha256(normalized).equalsIgnoreCase(raw) : normalized.equals(plain);
            if (same) {
                tenants.add(tenancy.tenantId());
                leases.add(tenancy.leaseId());
            }
        }

        if (tenants.isEmpty()) {
            return new Match(null, "No tenant with this phone number has an active lease");
        }
        if (tenants.size() > 1) {
            return new Match(null, "More than one tenant has this phone number");
        }
        if (leases.size() > 1) {
            return new Match(null, "This tenant has more than one active lease, so the payment needs an account number");
        }
        return new Match(leases.get(0), null);
    }

    // ------------------------------------------------------------------ staff

    /** Newest first. Every filter is optional. */
    @Transactional(readOnly = true)
    public Page<C2bItem> search(C2bStatus status, boolean attention, String q, Paging paging) {
        StringBuilder sql = new StringBuilder(SELECT);
        Map<String, Object> params = new HashMap<>();

        if (status != null) {
            sql.append(" AND c.status = :status");
            params.put("status", status.name());
        }
        if (attention) {
            sql.append(" AND c.status IN ('PARTIAL', 'UNMATCHED')");
        }
        if (q != null && !q.isBlank()) {
            sql.append(" AND (lower(c.trans_id) LIKE :pattern OR lower(coalesce(c.bill_ref, '')) LIKE :pattern"
                + " OR lower(coalesce(c.payer_name, '')) LIKE :pattern OR lower(coalesce(t.full_name, '')) LIKE :pattern)");
            params.put("pattern", "%" + q.trim().toLowerCase() + "%");
        }

        return PagedQuery.run(jdbc, sql.toString(), params,
            "ORDER BY COALESCE(c.trans_time, c.received_at) DESC, c.id", paging, MAPPER);
    }

    @Transactional(readOnly = true)
    public C2bItem get(UUID id) {
        List<C2bItem> found = jdbc.sql(SELECT + " AND c.id = :id").param("id", id).query(MAPPER).list();
        if (found.isEmpty()) {
            throw new IllegalArgumentException("Paybill payment not found: " + id);
        }
        return found.get(0);
    }

    @Transactional(readOnly = true)
    public long attentionCount() {
        return jdbc.sql("SELECT count(*) FROM c2b_transactions WHERE status IN ('PARTIAL', 'UNMATCHED')")
            .query(Long.class).single();
    }

    /** A tenant's open invoices, oldest first, for choosing where a waiting payment belongs. */
    @Transactional(readOnly = true)
    public List<CandidateInvoice> openInvoicesOf(UUID tenantId) {
        return jdbc.sql("SELECT i.id, i.period_month, pr.name AS property_name, u.unit_number,"
                + " (i.total_amount - i.amount_paid) AS balance"
                + " FROM invoices i"
                + " JOIN leases l ON l.id = i.lease_id"
                + " JOIN units u ON u.id = l.unit_id"
                + " JOIN properties pr ON pr.id = u.property_id"
                + " WHERE l.tenant_id = :tenant AND i.total_amount > i.amount_paid"
                + " ORDER BY i.period_month, pr.name, u.unit_number, i.id")
            .param("tenant", tenantId)
            .query((rs, n) -> new CandidateInvoice(
                rs.getObject("id", UUID.class),
                rs.getObject("period_month", LocalDate.class),
                rs.getString("property_name"),
                rs.getString("unit_number"),
                rs.getBigDecimal("balance")))
            .list();
    }

    /** Staff decision: the unapplied money belongs on this invoice. All of it, or nothing. */
    public C2bItem assign(User actor, UUID id, UUID invoiceId, String note) {
        return required.execute(status -> {
            OpenRow row = lockOpen(id);

            if (row.leaseId() != null) {
                Long same = jdbc.sql("SELECT count(*) FROM invoices i JOIN leases l ON l.id = i.lease_id"
                        + " WHERE i.id = :invoice AND l.tenant_id = (SELECT tenant_id FROM leases WHERE id = :lease)")
                    .param("invoice", invoiceId)
                    .param("lease", row.leaseId())
                    .query(Long.class)
                    .single();
                if (same == null || same == 0) {
                    throw new IllegalArgumentException("Choose an invoice of the same tenant as this payment");
                }
            }

            BigDecimal unapplied = row.amount().subtract(row.applied());
            payments.applyExternalPayment(invoiceId, unapplied, "C2B " + row.transId(), true);

            jdbc.sql("UPDATE c2b_transactions SET applied_amount = amount, status = 'RESOLVED', payer_name = NULL,"
                    + " resolved_at = now(), resolved_by = :actor, note = CAST(:note AS varchar) WHERE id = :id")
                .param("actor", actor.getId())
                .param("note", cleanNote(note))
                .param("id", id)
                .update();

            audit.record(AuditAction.C2B_PAYMENT_ASSIGNED, "C2B_TRANSACTION", id,
                "Applied " + unapplied.toPlainString() + " of Paybill/Till payment " + row.transId() + " to an invoice");
            return get(id);
        });
    }

    /** Staff decision: the unapplied money was dealt with outside the system (for example refunded). */
    public C2bItem resolveOutsideTheSystem(User actor, UUID id, String note) {
        return required.execute(status -> {
            OpenRow row = lockOpen(id);
            String cleaned = cleanNote(note);
            if (cleaned == null) {
                throw new IllegalArgumentException("A note is required to mark a payment as handled outside the system");
            }

            jdbc.sql("UPDATE c2b_transactions SET status = 'RESOLVED', payer_name = NULL, resolved_at = now(),"
                    + " resolved_by = :actor, note = :note WHERE id = :id")
                .param("actor", actor.getId())
                .param("note", cleaned)
                .param("id", id)
                .update();

            audit.record(AuditAction.C2B_PAYMENT_RESOLVED_MANUALLY, "C2B_TRANSACTION", id,
                "Marked " + row.amount().subtract(row.applied()).toPlainString() + " of Paybill/Till payment "
                    + row.transId() + " as handled outside the system; not applied to any invoice");
            return get(id);
        });
    }

    private OpenRow lockOpen(UUID id) {
        String status;
        OpenRow row;
        List<Object[]> found = new ArrayList<>();
        jdbc.sql("SELECT trans_id, amount, applied_amount, lease_id, status FROM c2b_transactions"
                + " WHERE id = :id FOR UPDATE")
            .param("id", id)
            .query(rs -> {
                found.add(new Object[] {rs.getString("trans_id"), rs.getBigDecimal("amount"),
                    rs.getBigDecimal("applied_amount"), rs.getObject("lease_id", UUID.class), rs.getString("status")});
            });
        if (found.isEmpty()) {
            throw new IllegalArgumentException("Paybill payment not found: " + id);
        }
        Object[] values = found.get(0);
        status = (String) values[4];
        if (!"PARTIAL".equals(status) && !"UNMATCHED".equals(status)) {
            throw new IllegalArgumentException("This payment has already been dealt with");
        }
        row = new OpenRow((String) values[0], (BigDecimal) values[1], (BigDecimal) values[2], (UUID) values[3]);
        return row;
    }

    // ------------------------------------------------------------------ small helpers

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static BigDecimal parseAmount(Object raw) {
        if (raw == null) {
            throw new IllegalArgumentException("TransAmount is missing");
        }
        try {
            BigDecimal amount = new BigDecimal(String.valueOf(raw).trim()).setScale(2, RoundingMode.HALF_UP);
            if (amount.signum() <= 0) {
                throw new IllegalArgumentException("TransAmount must be more than zero");
            }
            return amount;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("TransAmount is not a number");
        }
    }

    private static Timestamp parseTime(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Timestamp.from(LocalDateTime.parse(raw.trim(), TRANS_TIME).atZone(NAIROBI).toInstant());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String joinNames(String... parts) {
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (part != null && !part.isBlank()) {
                if (out.length() > 0) {
                    out.append(' ');
                }
                out.append(part.trim());
            }
        }
        return out.toString();
    }

    private static String clean(String value, int max) {
        if (value == null) {
            return null;
        }
        String result = value.replaceAll("\\p{Cntrl}", " ").trim();
        if (result.isEmpty()) {
            return null;
        }
        return result.length() > max ? result.substring(0, max) : result;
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

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
