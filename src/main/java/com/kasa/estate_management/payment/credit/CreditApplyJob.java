package com.kasa.estate_management.payment.credit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Every hour, puts credit towards invoices that have appeared since (for example after the monthly invoicing). */
@Component
public class CreditApplyJob {

    private static final Logger log = LoggerFactory.getLogger(CreditApplyJob.class);

    private final CreditService credit;

    public CreditApplyJob(CreditService credit) {
        this.credit = credit;
    }

    @Scheduled(cron = "0 15 * * * *", zone = "Africa/Nairobi")
    public void run() {
        int helped = credit.applyAll();
        if (helped > 0) {
            log.info("Applied credit for {} tenant(s)", helped);
        }
    }
}
