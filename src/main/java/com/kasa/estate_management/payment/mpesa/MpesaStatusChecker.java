package com.kasa.estate_management.payment.mpesa;

import com.kasa.estate_management.payment.mpesa.MpesaClient.StkQueryResult;
import com.kasa.estate_management.payment.service.PaymentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Asks Safaricom what happened to a prompt that never got an answer, and records the result. This is a separate
 * bean from PaymentService on purpose: it calls PaymentService from outside, so each step runs in its own
 * transaction, and no transaction is held open while waiting for Safaricom.
 */
@Component
public class MpesaStatusChecker {

    public enum Outcome { CONFIRMED, FAILED, STILL_PENDING, NOT_PENDING, UNAVAILABLE }

    private static final Logger log = LoggerFactory.getLogger(MpesaStatusChecker.class);

    private final MpesaClient mpesaClient;
    private final PaymentService paymentService;

    public MpesaStatusChecker(MpesaClient mpesaClient, PaymentService paymentService) {
        this.mpesaClient = mpesaClient;
        this.paymentService = paymentService;
    }

    public Outcome check(UUID paymentId) {
        if (!mpesaClient.isConfigured()) {
            return Outcome.UNAVAILABLE;
        }

        Optional<String> checkout = paymentService.pendingMpesaCheckoutId(paymentId);
        if (checkout.isEmpty()) {
            return Outcome.NOT_PENDING;
        }
        String checkoutId = checkout.get();

        paymentService.recordStatusCheck(paymentId);

        StkQueryResult result;
        try {
            result = mpesaClient.stkQuery(checkoutId);
        } catch (RuntimeException e) {
            log.warn("Could not ask M-Pesa about payment {}: {}", paymentId, e.getMessage());
            return Outcome.UNAVAILABLE;
        }

        if (result.processing()) {
            return Outcome.STILL_PENDING;
        }

        String code = result.resultCode() == null ? "" : result.resultCode().trim();
        if ("0".equals(code)) {
            paymentService.confirmFromStatusQuery(checkoutId);
            return Outcome.CONFIRMED;
        }

        int failureCode;
        try {
            failureCode = Integer.parseInt(code);
        } catch (NumberFormatException e) {
            log.warn("M-Pesa returned an unreadable result code '{}' for payment {}", code, paymentId);
            return Outcome.UNAVAILABLE;
        }

        paymentService.handleMpesaCallback(checkoutId, failureCode, result.resultDesc(), null, null);
        return Outcome.FAILED;
    }
}
