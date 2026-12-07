package com.kasa.estate_management.billing.service;

import com.kasa.estate_management.billing.dto.InvoiceViews.InvoiceListItem;
import com.kasa.estate_management.billing.model.InvoiceStatus;
import com.kasa.estate_management.common.Page;
import com.kasa.estate_management.common.PagedQuery;
import com.kasa.estate_management.common.Paging;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.sql.Date;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Read-only invoice lists for the staff screens. One query, so there is no per-row lookup. */
@Service
public class InvoiceQueryService {

    private static final String SELECT = """
        SELECT i.id, i.lease_id, i.period_month, i.rent_amount, i.utility_amount, i.penalty_amount,
               i.total_amount, i.amount_paid, (i.total_amount - i.amount_paid) AS balance,
               i.status, i.due_date,
               p.id AS property_id, p.name AS property_name, u.unit_number,
               t.id AS tenant_id, t.full_name AS tenant_name
        FROM invoices i
        JOIN leases l ON l.id = i.lease_id
        JOIN units u ON u.id = l.unit_id
        JOIN properties p ON p.id = u.property_id
        JOIN tenants t ON t.id = l.tenant_id
        WHERE 1 = 1""";

    private static final RowMapper<InvoiceListItem> MAPPER = (rs, rowNum) -> new InvoiceListItem(
        rs.getObject("id", UUID.class),
        rs.getObject("lease_id", UUID.class),
        rs.getObject("property_id", UUID.class),
        rs.getString("property_name"),
        rs.getString("unit_number"),
        rs.getObject("tenant_id", UUID.class),
        rs.getString("tenant_name"),
        rs.getObject("period_month", LocalDate.class),
        rs.getBigDecimal("rent_amount"),
        rs.getBigDecimal("utility_amount"),
        rs.getBigDecimal("penalty_amount"),
        rs.getBigDecimal("total_amount"),
        rs.getBigDecimal("amount_paid"),
        rs.getBigDecimal("balance"),
        InvoiceStatus.valueOf(rs.getString("status")),
        rs.getObject("due_date", LocalDate.class));

    private final JdbcClient jdbc;

    public InvoiceQueryService(DataSource dataSource) {
        this.jdbc = JdbcClient.create(dataSource);
    }

    /** Every filter is optional. Any date inside a month selects that month. */
    @Transactional(readOnly = true)
    public Page<InvoiceListItem> search(InvoiceStatus status, LocalDate month, String q, Paging paging) {
        StringBuilder sql = new StringBuilder(SELECT);
        Map<String, Object> params = new HashMap<>();

        if (status != null) {
            sql.append(" AND i.status = :status");
            params.put("status", status.name());
        }
        if (month != null) {
            sql.append(" AND i.period_month = :month");
            params.put("month", Date.valueOf(month.withDayOfMonth(1)));
        }
        if (q != null && !q.isBlank()) {
            sql.append(" AND (lower(t.full_name) LIKE :pattern OR lower(u.unit_number) LIKE :pattern"
                + " OR lower(p.name) LIKE :pattern)");
            params.put("pattern", "%" + q.trim().toLowerCase() + "%");
        }

        return PagedQuery.run(jdbc, sql.toString(), params,
            "ORDER BY i.period_month DESC, p.name, u.unit_number, i.id", paging, MAPPER);
    }

    @Transactional(readOnly = true)
    public InvoiceListItem get(UUID id) {
        List<InvoiceListItem> found = jdbc.sql(SELECT + " AND i.id = :id")
            .param("id", id)
            .query(MAPPER)
            .list();
        if (found.isEmpty()) {
            throw new IllegalArgumentException("Invoice not found: " + id);
        }
        return found.get(0);
    }
}
