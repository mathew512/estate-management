package com.kasa.estate_management.payment.c2b;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class C2bRetryJob {

    private static final Logger log = LoggerFactory.getLogger(C2bRetryJob.class);

    private final C2bService c2b;

    public C2bRetryJob(C2bService c2b) {
        this.c2b = c2b;
    }

    @Scheduled(fixedDelay = 120_000, initialDelay = 60_000)
    public void run() {
        int done = c2b.retryReceived();
        if (done > 0) {
            log.info("Processed {} stored Paybill/Till payment(s) that had been waiting", done);
        }
    }
}
