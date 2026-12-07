package com.kasa.estate_management.security;

import java.time.Instant;
import java.util.UUID;

public record SecurityEventItem(
    UUID id,
    Instant occurredAt,
    String kind,
    String account,
    boolean knownAccount,
    String ipAddress,
    String detail
) {}
