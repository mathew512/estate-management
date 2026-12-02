package com.kasa.estate_management.tenant.service;

import com.kasa.estate_management.tenant.dto.DirectoryDtos.LeaseListItem;
import com.kasa.estate_management.tenant.dto.DirectoryDtos.TenantListItem;
import com.kasa.estate_management.tenant.model.LeaseStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Read-only lists for the staff screens. One query each, so there is no per-row lookup. */
@Service
public class TenantLeaseQueryService {

    private static final int TENANT_LIMIT = 200;
    private static final int LEASE_LIMIT = 300;

    private final JdbcClient jdbc;

    public TenantLeaseQueryService(DataSource dataSource) {
        this.jdbc = JdbcClient.create(dataSource);
    }

    @Transactional(readOnly = true)
    public List<TenantListItem> tenants(String query) {
        StringBuilder sql = new StringBuilder("""
            SELECT t.id, t.full_name, t.phone_number, t.email, t.is_active, t.created_at,
                   (t.user_id IS NOT NULL) AS has_login,
                   COALESCE(string_agg(p.name || ' / ' || u.unit_number, ', ' ORDER BY p.name, u.unit_number)
                            FILTER (WHERE l.id IS NOT NULL), '') AS current_units
            FROM tenants t
            LEFT JOIN leases l ON l.tenant_id = t.id AND l.status = 'ACTIVE'
            LEFT JOIN units u ON u.id = l.unit_id
            LEFT JOIN properties p ON p.id = u.property_id
            WHERE 1 = 1""");
        Map<String, Object> params = new HashMap<>();

        if (query != null && !query.isBlank()) {
            sql.append(" AND (lower(t.full_name) LIKE :pattern OR t.phone_number LIKE :pattern)");
            params.put("pattern", "%" + query.trim().toLowerCase() + "%");
        }

        sql.append(" GROUP BY t.id ORDER BY t.full_name LIMIT :limit");
        params.put("limit", TENANT_LIMIT);

        return jdbc.sql(sql.toString())
            .params(params)
            .query((rs, rowNum) -> new TenantListItem(
                rs.getObject("id", UUID.class),
                rs.getString("full_name"),
                rs.getString("phone_number"),
                rs.getString("email"),
                rs.getBoolean("is_active"),
                rs.getBoolean("has_login"),
                rs.getString("current_units"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant()))
            .list();
    }

    @Transactional(readOnly = true)
    public List<LeaseListItem> leases(LeaseStatus status) {
        StringBuilder sql = new StringBuilder("""
            SELECT l.id, l.status, l.start_date, l.end_date, l.monthly_rent, l.deposit_amount,
                   p.id AS property_id, p.name AS property_name, u.id AS unit_id, u.unit_number,
                   t.id AS tenant_id, t.full_name AS tenant_name
            FROM leases l
            JOIN units u ON u.id = l.unit_id
            JOIN properties p ON p.id = u.property_id
            JOIN tenants t ON t.id = l.tenant_id
            WHERE 1 = 1""");
        Map<String, Object> params = new HashMap<>();

        if (status != null) {
            sql.append(" AND l.status = :status");
            params.put("status", status.name());
        }

        sql.append(" ORDER BY l.status, p.name, u.unit_number, l.start_date DESC LIMIT :limit");
        params.put("limit", LEASE_LIMIT);

        return jdbc.sql(sql.toString())
            .params(params)
            .query((rs, rowNum) -> new LeaseListItem(
                rs.getObject("id", UUID.class),
                LeaseStatus.valueOf(rs.getString("status")),
                rs.getObject("property_id", UUID.class),
                rs.getString("property_name"),
                rs.getObject("unit_id", UUID.class),
                rs.getString("unit_number"),
                rs.getObject("tenant_id", UUID.class),
                rs.getString("tenant_name"),
                rs.getObject("start_date", LocalDate.class),
                rs.getObject("end_date", LocalDate.class),
                rs.getBigDecimal("monthly_rent"),
                rs.getBigDecimal("deposit_amount")))
            .list();
    }
}
