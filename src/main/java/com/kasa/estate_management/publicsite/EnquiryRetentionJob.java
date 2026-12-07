package com.kasa.estate_management.publicsite;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class EnquiryRetentionJob {

    private static final Logger log = LoggerFactory.getLogger(EnquiryRetentionJob.class);

    private final EnquiryService enquiries;
    private final int retentionDays;

    public EnquiryRetentionJob(EnquiryService enquiries,
                               @Value("${enquiries.retention-days:365}") int retentionDays) {
        this.enquiries = enquiries;
        this.retentionDays = retentionDays;
    }

    @Scheduled(cron = "0 30 2 * * *", zone = "Africa/Nairobi")
    public void purge() {
        if (retentionDays < 30) {
            log.warn("enquiries.retention-days is {}; it must be at least 30, so nothing was deleted", retentionDays);
            return;
        }
        int removed = enquiries.purgeClosedOlderThan(retentionDays);
        if (removed > 0) {
            log.info("Deleted {} closed enquiries older than {} days", removed, retentionDays);
        }
    }
}
