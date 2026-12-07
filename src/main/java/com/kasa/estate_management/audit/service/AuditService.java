package com.kasa.estate_management.audit.service;

import com.kasa.estate_management.audit.dto.AuditDtos.AuditEntryResponse;
import com.kasa.estate_management.audit.model.AuditAction;
import com.kasa.estate_management.auth.model.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);
    private static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");
    private static final int MAX_LIMIT = 500;
    private static final String REMOVED = "(removed account)";

    // Names are looked up here, so the permanent table never has to hold them.
    private static final String SELECT =
        "SELECT a.id, a.occurred_at, a.actor_id, a.actor_label, a.actor_role, a.action, a.entity_type,"
            + " a.entity_id, a.subject_id, a.summary,"
            + " ua.email AS actor_email, us.email AS subject_email, ue.email AS entity_email"
            + " FROM audit_log a"
            + " LEFT JOIN users ua ON ua.id = a.actor_id"
            + " LEFT JOIN users us ON us.id = a.subject_id"
            + " LEFT JOIN users ue ON a.entity_type = 'USER' AND CAST(ue.id AS text) = a.entity_id"
            + " WHERE 1 = 1";

    private record Actor(UUID id, String role) {}

    private final AuditWriter writer;
    private final JdbcClient jdbc;

    public AuditService(AuditWriter writer, DataSource dataSource) {
        this.writer = writer;
        this.jdbc = JdbcClient.create(dataSource);
    }

    /**
     * Records an event for the current user (or SYSTEM when nobody is logged in), inside the
     * caller's transaction. It fails the caller on purpose: no unaudited business changes.
     */
    public void record(AuditAction action, String entityType, UUID entityId, String summary) {
        record(action, entityType, entityId, summary, null);
    }

    /** Same, naming a second person involved (for example who a complaint was assigned to). */
    public void record(AuditAction action, String entityType, UUID entityId, String summary, UUID subjectId) {
        Actor actor = currentActor();
        writer.write(actor.id(), actor.role(), action, entityType, entityId, summary, subjectId);
    }

    /** For a named actor, for example a person using a public endpoint where nobody is logged in yet. */
    public void recordAs(UUID actorId, String actorRole, AuditAction action, String entityType,
                         UUID entityId, String summary) {
        writer.write(actorId, actorRole, action, entityType, entityId, summary, null);
    }

    /** Own transaction, never throws. For events where an audit problem must not break the request. */
    public void recordBestEffort(AuditAction action, String entityType, UUID entityId, String summary) {
        Actor actor = currentActor();
        recordBestEffortAs(actor.id(), actor.role(), action, entityType, entityId, summary);
    }

    public void recordBestEffortAs(UUID actorId, String actorRole, AuditAction action, String entityType,
                                   UUID entityId, String summary) {
        try {
            writer.writeInNewTransaction(actorId, actorRole, action, entityType, entityId, summary, null);
        } catch (RuntimeException e) {
            log.error("Could not write audit entry {}", action, e);
        }
    }

    public List<AuditEntryResponse> search(String entityType, String entityId, UUID actorId, String action,
                                           LocalDate from, LocalDate to, int limit) {
        StringBuilder sql = new StringBuilder(SELECT);
        Map<String, Object> params = new HashMap<>();

        if (hasText(entityType)) {
            sql.append(" AND a.entity_type = :entityType");
            params.put("entityType", entityType.trim().toUpperCase());
        }
        if (hasText(entityId)) {
            sql.append(" AND a.entity_id = :entityId");
            params.put("entityId", entityId.trim());
        }
        if (actorId != null) {
            sql.append(" AND a.actor_id = :actorId");
            params.put("actorId", actorId);
        }
        if (hasText(action)) {
            sql.append(" AND a.action = :action");
            params.put("action", action.trim().toUpperCase());
        }
        if (from != null) {
            sql.append(" AND a.occurred_at >= :from");
            params.put("from", Timestamp.from(from.atStartOfDay(NAIROBI).toInstant()));
        }
        if (to != null) {
            sql.append(" AND a.occurred_at < :to");
            params.put("to", Timestamp.from(to.plusDays(1).atStartOfDay(NAIROBI).toInstant()));
        }

        sql.append(" ORDER BY a.occurred_at DESC LIMIT :limit");
        params.put("limit", Math.max(1, Math.min(limit, MAX_LIMIT)));

        return jdbc.sql(sql.toString())
            .params(params)
            .query((rs, rowNum) -> {
                UUID actor = rs.getObject("actor_id", UUID.class);
                UUID subjectId = rs.getObject("subject_id", UUID.class);
                String type = rs.getString("entity_type");
                String entity = rs.getString("entity_id");

                String actorName = actor == null
                    ? ("SYSTEM".equals(rs.getString("actor_label")) ? "SYSTEM" : "(unknown)")
                    : orRemoved(rs.getString("actor_email"));
                String entityLabel = ("USER".equals(type) && entity != null) ? orRemoved(rs.getString("entity_email")) : null;
                String subject = subjectId == null ? null : orRemoved(rs.getString("subject_email"));

                return new AuditEntryResponse(
                    rs.getObject("id", UUID.class),
                    rs.getObject("occurred_at", OffsetDateTime.class).toInstant(),
                    actor,
                    actorName,
                    rs.getString("actor_role"),
                    rs.getString("action"),
                    type,
                    entity,
                    entityLabel,
                    subject,
                    rs.getString("summary"));
            })
            .list();
    }

    private Actor currentActor() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof User user) {
            return new Actor(user.getId(), user.getRole().name());
        }
        return new Actor(null, null);
    }

    private static String orRemoved(String email) {
        return email != null ? email : REMOVED;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
