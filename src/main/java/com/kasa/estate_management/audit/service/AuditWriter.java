package com.kasa.estate_management.audit.service;

import com.kasa.estate_management.audit.model.AuditAction;
import com.kasa.estate_management.audit.model.AuditLog;
import com.kasa.estate_management.audit.repository.AuditLogRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;
import java.util.regex.Pattern;

@Component
public class AuditWriter {

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");

    private final AuditLogRepository repository;

    public AuditWriter(AuditLogRepository repository) {
        this.repository = repository;
    }

    /** Joins the caller's transaction: if the business change rolls back, so does this entry. */
    @Transactional
    public void write(UUID actorId, String actorRole, AuditAction action, String entityType,
                      UUID entityId, String summary, UUID subjectId) {
        save(actorId, actorRole, action, entityType, entityId, summary, subjectId);
    }

    /** Commits on its own, so the entry survives even if the caller's request later fails. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void writeInNewTransaction(UUID actorId, String actorRole, AuditAction action, String entityType,
                                      UUID entityId, String summary, UUID subjectId) {
        save(actorId, actorRole, action, entityType, entityId, summary, subjectId);
    }

    private void save(UUID actorId, String actorRole, AuditAction action, String entityType,
                      UUID entityId, String summary, UUID subjectId) {
        repository.save(AuditLog.builder()
            .actorId(actorId)
            // Only the kind of actor is stored. Who it was is looked up from the users table when the log is read.
            .actorLabel(actorId == null ? "SYSTEM" : "USER")
            .actorRole(actorRole)
            .action(action.name())
            .entityType(truncate(clean(entityType), 40))
            .entityId(entityId == null ? null : entityId.toString())
            .subjectId(subjectId)
            // A safety net: whatever a caller writes, an email address never reaches this permanent table.
            .summary(truncate(EMAIL.matcher(clean(summary)).replaceAll("[email removed]"), 500))
            .build());
    }

    private static String clean(String text) {
        return text == null ? "" : text.replaceAll("\\p{Cntrl}", " ").trim();
    }

    private static String truncate(String text, int max) {
        return text.length() > max ? text.substring(0, max) : text;
    }
}
