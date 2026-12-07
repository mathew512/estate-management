package com.kasa.estate_management.publicsite;

import com.kasa.estate_management.audit.model.AuditAction;
import com.kasa.estate_management.audit.service.AuditService;
import com.kasa.estate_management.auth.model.User;
import com.kasa.estate_management.publicsite.EnquiryDtos.EnquiryItem;
import com.kasa.estate_management.publicsite.EnquiryDtos.EnquiryStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Staff side of the website enquiries. Every query is built from pieces that start with a space. */
@Service
public class EnquiryService {

    private static final int LIMIT = 200;
    private static final int MIN_RETENTION_DAYS = 30;

    private static final String SELECT =
        "SELECT e.id, e.kind, e.status, e.full_name, e.phone_number, e.email, e.message, e.note,"
            + " e.unit_id, e.created_at, e.updated_at, h.full_name AS handled_by_name,"
            + " CASE WHEN u.id IS NULL THEN NULL ELSE p.name || ' / ' || u.unit_number END AS unit_label"
            + " FROM enquiries e"
            + " LEFT JOIN units u ON u.id = e.unit_id"
            + " LEFT JOIN properties p ON p.id = u.property_id"
            + " LEFT JOIN users h ON h.id = e.handled_by"
            + " WHERE 1 = 1";

    private static final RowMapper<EnquiryItem> MAPPER = (rs, rowNum) -> {
        OffsetDateTime updated = rs.getObject("updated_at", OffsetDateTime.class);
        return new EnquiryItem(
            rs.getObject("id", UUID.class),
            rs.getString("kind"),
            EnquiryStatus.valueOf(rs.getString("status")),
            rs.getString("full_name"),
            rs.getString("phone_number"),
            rs.getString("email"),
            rs.getString("message"),
            rs.getObject("unit_id", UUID.class),
            rs.getString("unit_label"),
            rs.getString("note"),
            rs.getString("handled_by_name"),
            rs.getObject("created_at", OffsetDateTime.class).toInstant(),
            updated == null ? null : updated.toInstant());
    };

    private final JdbcClient jdbc;
    private final AuditService audit;

    public EnquiryService(DataSource dataSource, AuditService audit) {
        this.jdbc = JdbcClient.create(dataSource);
        this.audit = audit;
    }

    /** New ones first, then contacted, then closed; newest first within each. */
    @Transactional(readOnly = true)
    public List<EnquiryItem> search(EnquiryStatus status, String q) {
        StringBuilder sql = new StringBuilder(SELECT);
        Map<String, Object> params = new HashMap<>();

        if (status != null) {
            sql.append(" AND e.status = :status");
            params.put("status", status.name());
        }
        if (q != null && !q.isBlank()) {
            sql.append(" AND (lower(e.full_name) LIKE :pattern OR e.phone_number LIKE :pattern"
                + " OR lower(coalesce(e.email, '')) LIKE :pattern OR lower(e.message) LIKE :pattern)");
            params.put("pattern", "%" + q.trim().toLowerCase() + "%");
        }

        sql.append(" ORDER BY CASE e.status WHEN 'NEW' THEN 0 WHEN 'CONTACTED' THEN 1 ELSE 2 END,"
            + " e.created_at DESC LIMIT :limit");
        params.put("limit", LIMIT);

        return jdbc.sql(sql.toString()).params(params).query(MAPPER).list();
    }

    @Transactional(readOnly = true)
    public EnquiryItem get(UUID id) {
        List<EnquiryItem> found = jdbc.sql(SELECT + " AND e.id = :id").param("id", id).query(MAPPER).list();
        if (found.isEmpty()) {
            throw new IllegalArgumentException("Enquiry not found: " + id);
        }
        return found.get(0);
    }

    @Transactional(readOnly = true)
    public long newCount() {
        return jdbc.sql("SELECT count(*) FROM enquiries WHERE status = 'NEW'").query(Long.class).single();
    }

    @Transactional
    public EnquiryItem update(User actor, UUID id, EnquiryStatus status, String note) {
        String previous = jdbc.sql("SELECT status FROM enquiries WHERE id = :id FOR UPDATE")
            .param("id", id)
            .query(String.class)
            .optional()
            .orElseThrow(() -> new IllegalArgumentException("Enquiry not found: " + id));

        String cleaned = clean(note);
        jdbc.sql("UPDATE enquiries SET status = :status, note = CAST(:note AS varchar),"
                + " updated_at = now(), handled_by = :actor WHERE id = :id")
            .param("status", status.name())
            .param("note", cleaned)
            .param("actor", actor.getId())
            .param("id", id)
            .update();

        // The person's name, phone and message are deliberately left out of the audit trail.
        audit.record(AuditAction.ENQUIRY_UPDATED, "ENQUIRY", id,
            "Enquiry status " + previous + " to " + status + (cleaned != null ? " (note saved)" : ""));
        return get(id);
    }

    @Transactional
    public void delete(UUID id) {
        int removed = jdbc.sql("DELETE FROM enquiries WHERE id = :id").param("id", id).update();
        if (removed == 0) {
            throw new IllegalArgumentException("Enquiry not found: " + id);
        }
        audit.record(AuditAction.ENQUIRY_DELETED, "ENQUIRY", id, "Deleted an enquiry");
    }

    /** Deletes closed enquiries whose last update is older than the retention period. Returns how many. */
    @Transactional
    public int purgeClosedOlderThan(int days) {
        if (days < MIN_RETENTION_DAYS) {
            throw new IllegalArgumentException("Retention must be at least " + MIN_RETENTION_DAYS + " days");
        }
        int removed = jdbc.sql("DELETE FROM enquiries WHERE status = 'CLOSED'"
                + " AND COALESCE(updated_at, created_at) < now() - (CAST(:days AS integer) * interval '1 day')")
            .param("days", days)
            .update();
        if (removed > 0) {
            audit.record(AuditAction.ENQUIRIES_PURGED, "ENQUIRY", null,
                "Deleted " + removed + " closed enquiries older than " + days + " days");
        }
        return removed;
    }

    private static String clean(String text) {
        if (text == null) {
            return null;
        }
        String result = text.replaceAll("[\\p{Cntrl}&&[^\\n\\r]]", "").trim();
        return result.isEmpty() ? null : result;
    }
}
