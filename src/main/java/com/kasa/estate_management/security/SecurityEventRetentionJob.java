package com.kasa.estate_management.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class SecurityEventRetentionJob {

    private static final Logger log = LoggerFactory.getLogger(SecurityEventRetentionJob.class);

    private final SecurityEventService events;
    private final int retentionDays;

    public SecurityEventRetentionJob(SecurityEventService events,
                                     @Value("${security-events.retention-days:90}") int retentionDays) {
        this.events = events;
        this.retentionDays = retentionDays;
    }

    @Scheduled(cron = "0 45 2 * * *", zone = "Africa/Nairobi")
    public void purge() {
        if (retentionDays < 30) {
            log.warn("security-events.retention-days is {}; it must be at least 30, so nothing was deleted", retentionDays);
            return;
        }
        int removed = events.purgeOlderThan(retentionDays);
        if (removed > 0) {
            log.info("Deleted {} security events older than {} days", removed, retentionDays);
        }
    }
}
