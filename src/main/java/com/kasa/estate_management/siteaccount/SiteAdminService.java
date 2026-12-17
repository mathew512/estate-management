package com.kasa.estate_management.siteaccount;

import com.kasa.estate_management.audit.model.AuditAction;
import com.kasa.estate_management.audit.service.AuditService;
import com.kasa.estate_management.common.Page;
import com.kasa.estate_management.common.PagedQuery;
import com.kasa.estate_management.common.Paging;
import com.kasa.estate_management.siteaccount.SiteDtos.AccountListItem;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** What an administrator may do with website accounts: look, set a new password, delete. */
@Service
public class SiteAdminService {

    private static final RowMapper<AccountListItem> MAPPER = (rs, rowNum) -> {
        OffsetDateTime last = rs.getObject("last_login_at", OffsetDateTime.class);
        return new AccountListItem(
            rs.getObject("id", UUID.class),
            rs.getString("full_name"),
            rs.getString("email"),
            rs.getString("phone_number"),
            rs.getObject("created_at", OffsetDateTime.class).toInstant(),
            last == null ? null : last.toInstant(),
            rs.getLong("enquiries"));
    };

    private final JdbcClient jdbc;
    private final SiteAccountService accounts;
    private final AuditService audit;

    public SiteAdminService(DataSource dataSource, SiteAccountService accounts, AuditService audit) {
        this.jdbc = JdbcClient.create(dataSource);
        this.accounts = accounts;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public Page<AccountListItem> search(String q, Paging paging) {
        StringBuilder sql = new StringBuilder("SELECT a.id, a.full_name, a.email, a.phone_number, a.created_at,"
            + " a.last_login_at, (SELECT count(*) FROM enquiries e WHERE e.site_account_id = a.id) AS enquiries"
            + " FROM site_accounts a WHERE 1 = 1");
        Map<String, Object> params = new HashMap<>();
        if (q != null && !q.isBlank()) {
            sql.append(" AND (lower(a.full_name) LIKE :pattern OR lower(a.email) LIKE :pattern"
                + " OR a.phone_number LIKE :pattern)");
            params.put("pattern", "%" + q.trim().toLowerCase() + "%");
        }
        return PagedQuery.run(jdbc, sql.toString(), params, "ORDER BY a.created_at DESC, a.id", paging, MAPPER);
    }

    @Transactional
    public void resetPassword(UUID id, String newPassword) {
        accounts.setPassword(id, newPassword);
        audit.record(AuditAction.SITE_ACCOUNT_PASSWORD_RESET, "SITE_ACCOUNT", id,
            "Set a new password for a website account; it was signed out everywhere");
    }

    @Transactional
    public void delete(UUID id) {
        accounts.deleteById(id);
        audit.record(AuditAction.SITE_ACCOUNT_DELETED, "SITE_ACCOUNT", id,
            "Deleted a website account; the enquiries it sent were kept");
    }
}
