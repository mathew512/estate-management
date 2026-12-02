package com.kasa.estate_management.maintenance.service;

import com.kasa.estate_management.maintenance.dto.ComplaintViews.ComplaintView;
import com.kasa.estate_management.maintenance.model.ComplaintCategory;
import com.kasa.estate_management.maintenance.model.ComplaintPriority;
import com.kasa.estate_management.maintenance.model.ComplaintStatus;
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

/** Read-only complaint lists for the staff screens. One query, so there is no per-row lookup. */
@Service
public class ComplaintQueryService {

    private static final int LIMIT = 300;

    private static final String SELECT = """
        SELECT c.id, c.category, c.title, c.description, c.priority, c.status,
               c.resolution_notes, c.resolved_at, c.created_at, c.updated_at,
               u.id AS unit_id, u.unit_number, p.id AS property_id, p.name AS property_name,
               t.id AS tenant_id, t.full_name AS tenant_name,
               a.id AS assigned_id, a.full_name AS assigned_name
        FROM complaints c
        JOIN units u ON u.id = c.unit_id
        JOIN properties p ON p.id = u.property_id
        JOIN tenants t ON t.id = c.tenant_id
        LEFT JOIN users a ON a.id = c.assigned_to
        WHERE 1 = 1""";

    // A plain string with a leading space, so it can never be glued onto the filter before it.
    // (A text block would strip that space and turn ":assignedTo ORDER" into one parameter name.)
    private static final String ORDER_AND_LIMIT =
        " ORDER BY CASE c.status WHEN 'PENDING' THEN 0 WHEN 'IN_PROGRESS' THEN 1 WHEN 'RESOLVED' THEN 2 ELSE 3 END,"
            + " CASE c.priority WHEN 'URGENT' THEN 0 WHEN 'HIGH' THEN 1 WHEN 'NORMAL' THEN 2 ELSE 3 END,"
            + " c.created_at LIMIT :limit";

    private static final RowMapper<ComplaintView> MAPPER = (rs, rowNum) -> {
        OffsetDateTime resolved = rs.getObject("resolved_at", OffsetDateTime.class);
        return new ComplaintView(
            rs.getObject("id", UUID.class),
            rs.getObject("property_id", UUID.class),
            rs.getString("property_name"),
            rs.getObject("unit_id", UUID.class),
            rs.getString("unit_number"),
            rs.getObject("tenant_id", UUID.class),
            rs.getString("tenant_name"),
            ComplaintCategory.valueOf(rs.getString("category")),
            rs.getString("title"),
            rs.getString("description"),
            ComplaintPriority.valueOf(rs.getString("priority")),
            ComplaintStatus.valueOf(rs.getString("status")),
            rs.getObject("assigned_id", UUID.class),
            rs.getString("assigned_name"),
            rs.getString("resolution_notes"),
            resolved == null ? null : resolved.toInstant(),
            rs.getObject("created_at", OffsetDateTime.class).toInstant(),
            rs.getObject("updated_at", OffsetDateTime.class).toInstant());
    };

    private final JdbcClient jdbc;

    public ComplaintQueryService(DataSource dataSource) {
        this.jdbc = JdbcClient.create(dataSource);
    }

    /** Every filter is optional. Open work comes first, urgent before normal, oldest first. */
    @Transactional(readOnly = true)
    public List<ComplaintView> search(ComplaintStatus status, boolean openOnly, String q,
                                      UUID unitId, UUID assignedTo) {
        StringBuilder sql = new StringBuilder(SELECT);
        Map<String, Object> params = new HashMap<>();

        if (status != null) {
            sql.append(" AND c.status = :status");
            params.put("status", status.name());
        }
        if (openOnly) {
            sql.append(" AND c.status IN ('PENDING', 'IN_PROGRESS')");
        }
        if (unitId != null) {
            sql.append(" AND c.unit_id = :unitId");
            params.put("unitId", unitId);
        }
        if (assignedTo != null) {
            sql.append(" AND c.assigned_to = :assignedTo");
            params.put("assignedTo", assignedTo);
        }
        if (q != null && !q.isBlank()) {
            sql.append(" AND (lower(t.full_name) LIKE :pattern OR lower(u.unit_number) LIKE :pattern"
                + " OR lower(p.name) LIKE :pattern OR lower(c.title) LIKE :pattern)");
            params.put("pattern", "%" + q.trim().toLowerCase() + "%");
        }

        sql.append(ORDER_AND_LIMIT);
        params.put("limit", LIMIT);

        return jdbc.sql(sql.toString()).params(params).query(MAPPER).list();
    }

    @Transactional(readOnly = true)
    public ComplaintView get(UUID id) {
        List<ComplaintView> found = jdbc.sql(SELECT + " AND c.id = :id")
            .param("id", id)
            .query(MAPPER)
            .list();
        if (found.isEmpty()) {
            throw new IllegalArgumentException("Complaint not found: " + id);
        }
        return found.get(0);
    }
}
