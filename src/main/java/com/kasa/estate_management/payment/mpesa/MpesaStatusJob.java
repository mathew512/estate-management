package com.kasa.estate_management.payment.mpesa;

import com.kasa.estate_management.payment.service.PaymentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Every few minutes, asks Safaricom about prompts that have gone unanswered. Does nothing unless M-Pesa is set up. */
@Component
public class MpesaStatusJob {

    private static final Logger log = LoggerFactory.getLogger(MpesaStatusJob.class);
    private static final int BATCH = 50;

    private final MpesaClient mpesaClient;
    private final MpesaStatusChecker checker;
    private final PaymentService paymentService;
    private final boolean enabled;

    public MpesaStatusJob(MpesaClient mpesaClient, MpesaStatusChecker checker, PaymentService paymentService,
                          @Value("${mpesa.status-check.enabled:true}") boolean enabled) {
        this.mpesaClient = mpesaClient;
        this.checker = checker;
        this.paymentService = paymentService;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelay = 300_000, initialDelay = 120_000)
    public void run() {
        if (!enabled || !mpesaClient.isConfigured()) {
            return;
        }

        List<UUID> due = paymentService.paymentsDueForStatusCheck(BATCH);
        if (due.isEmpty()) {
            return;
        }

        Map<MpesaStatusChecker.Outcome, Integer> tally = new EnumMap<>(MpesaStatusChecker.Outcome.class);
        for (UUID id : due) {
            try {
                tally.merge(checker.check(id), 1, Integer::sum);
            } catch (RuntimeException e) {
                log.error("M-Pesa status check failed for payment {}", id, e);
            }
        }
        log.info("M-Pesa status check: looked at {} unanswered prompt(s): {}", due.size(), tally);
    }
}
