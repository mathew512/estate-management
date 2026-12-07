package com.kasa.estate_management.audit.dto;

import java.time.Instant;
import java.util.UUID;

public class AuditDtos {

    /**
     * The actor, the record (for user records) and the subject are shown by email, looked up when the log is
     * read. An account that has been erased shows as "(removed account)".
     */
    public record AuditEntryResponse(
        UUID id,
        Instant occurredAt,
        UUID actorId,
        String actor,
        String actorRole,
        String action,
        String entityType,
        String entityId,
        String entityLabel,
        String subject,
        String summary
    ) {}
}
