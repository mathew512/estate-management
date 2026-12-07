package com.kasa.estate_management.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Failed logins and blocks. Unlike the audit log, this holds typed emails and addresses, so it is
 * cleaned: nothing here is kept longer than the retention period.
 */
@Service
public class SecurityEventService {

    private static final Logger log = LoggerFactory.getLogger(SecurityEventService.class);
    private static final Set<String> KINDS = Set.of("LOGIN_FAILED", "LOGIN_BLOCKED");
    private static final int MIN_RETENTION_DAYS = 30;
    private static final int MAX_LIMIT = 500;

    private final JdbcClient jdbc;
    private final TransactionTemplate ownTransaction;

    public SecurityEventService(DataSource dataSource, PlatformTransactionManager transactionManager) {
        this.jdbc = JdbcClient.create(dataSource);
        this.ownTransaction = new TransactionTemplate(transactionManager);
        this.ownTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Records an event. If the typed email belongs to a real account, the account is linked and the typed
     * text is not stored again. Never throws: a logging problem must not break a login.
     */
    public void record(String kind, String typedEmail, String ip, String detail) {
        try {
            ownTransaction.executeWithoutResult(status -> insert(kind, typedEmail, ip, detail));
        } catch (RuntimeException e) {
            log.error("Could not write security event {}", kind, e);
        }
    }

    private void insert(String kind, String typedEmail, String ip, String detail) {
        String email = clean(typedEmail, 254);
        UUID userId = null;
        if (email != null) {
            userId = jdbc.sql("SELECT id FROM users WHERE lower(email) = lower(:email)")
                .param("email", email)
                .query((rs, n) -> rs.getObject(1, UUID.class))
                .optional()
                .orElse(null);
        }

        jdbc.sql("INSERT INTO security_events (kind, user_id, attempted_email, ip_address, detail)"
                + " VALUES (:kind, CAST(:user AS uuid), CAST(:email AS varchar), CAST(:ip AS varchar), :detail)")
            .param("kind", kind)
            .param("user", userId)
            .param("email", userId == null ? email : null)
            .param("ip", clean(ip, 64))
            .param("detail", clean(detail, 200) == null ? "" : clean(detail, 200))
            .update();
    }

    @Transactional(readOnly = true)
    public List<SecurityEventItem> recent(String kind, int limit) {
        if (kind != null && !kind.isBlank() && !KINDS.contains(kind)) {
            throw new IllegalArgumentException("Unknown event type: " + kind);
        }

        StringBuilder sql = new StringBuilder(
            "SELECT e.id, e.occurred_at, e.kind, e.ip_address, e.detail, e.attempted_email, e.user_id,"
                + " u.email AS user_email"
                + " FROM security_events e LEFT JOIN users u ON u.id = e.user_id"
                + " WHERE 1 = 1");
        Map<String, Object> params = new HashMap<>();

        if (kind != null && !kind.isBlank()) {
            sql.append(" AND e.kind = :kind");
            params.put("kind", kind);
        }
        sql.append(" ORDER BY e.occurred_at DESC LIMIT :limit");
        params.put("limit", Math.max(1, Math.min(limit, MAX_LIMIT)));

        return jdbc.sql(sql.toString())
            .params(params)
            .query((rs, n) -> {
                boolean known = rs.getObject("user_id", UUID.class) != null;
                String account = known ? rs.getString("user_email") : rs.getString("attempted_email");
                return new SecurityEventItem(
                    rs.getObject("id", UUID.class),
                    rs.getObject("occurred_at", OffsetDateTime.class).toInstant(),
                    rs.getString("kind"),
                    account,
                    known,
                    rs.getString("ip_address"),
                    rs.getString("detail"));
            })
            .list();
    }

    @Transactional
    public int purgeOlderThan(int days) {
        if (days < MIN_RETENTION_DAYS) {
            throw new IllegalArgumentException("Retention must be at least " + MIN_RETENTION_DAYS + " days");
        }
        return jdbc.sql("DELETE FROM security_events"
                + " WHERE occurred_at < now() - (CAST(:days AS integer) * interval '1 day')")
            .param("days", days)
            .update();
    }

    private static String clean(String text, int max) {
        if (text == null) {
            return null;
        }
        String result = text.replaceAll("\\p{Cntrl}", " ").trim();
        if (result.isEmpty()) {
            return null;
        }
        return result.length() > max ? result.substring(0, max) : result;
    }
}
