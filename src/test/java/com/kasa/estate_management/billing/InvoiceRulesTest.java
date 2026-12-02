package com.kasa.estate_management.billing;

import com.kasa.estate_management.billing.model.Invoice;
import com.kasa.estate_management.billing.model.InvoiceStatus;
import com.kasa.estate_management.billing.repository.InvoiceRepository;
import com.kasa.estate_management.payment.model.PaymentMethod;
import com.kasa.estate_management.payment.service.PaymentService;
import com.kasa.estate_management.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InvoiceRulesTest extends ApiTestSupport {

    @Autowired private PaymentService paymentService;
    @Autowired private InvoiceRepository invoiceRepository;

    @Test
    void aFullyPaidInvoiceCannotTakeAPenalty() {
        UUID id = tenantWithInvoice("10000").invoiceId();
        paymentService.recordManualPayment(id, new BigDecimal("10000"), PaymentMethod.CASH, "FULL");

        assertThatThrownBy(() -> invoiceService.applyPenalty(id, new BigDecimal("500")))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("fully paid");

        assertThat(reload(id).getPenaltyAmount()).isEqualByComparingTo("0");
    }

    @Test
    void aPenaltyOnAnOpenInvoiceRaisesTheTotalAndTheBalance() {
        UUID id = tenantWithInvoice("10000").invoiceId();

        invoiceService.applyPenalty(id, new BigDecimal("500"));
        invoiceService.applyPenalty(id, new BigDecimal("250"));

        Invoice invoice = reload(id);
        assertThat(invoice.getPenaltyAmount()).isEqualByComparingTo("750");
        assertThat(invoice.getTotalAmount()).isEqualByComparingTo("10750");
    }

    @Test
    void aPenaltyAndAPaymentAtTheSameTimeBothSurvive() throws Exception {
        for (int round = 0; round < 8; round++) {
            UUID id = tenantWithInvoice("10000").invoiceId();

            runTogether(
                () -> {
                    paymentService.recordManualPayment(id, new BigDecimal("4000"), PaymentMethod.CASH, "RACE");
                    return null;
                },
                () -> {
                    invoiceService.applyPenalty(id, new BigDecimal("500"));
                    return null;
                });

            Invoice invoice = reload(id);
            assertThat(invoice.getAmountPaid()).as("round " + round + ": the payment").isEqualByComparingTo("4000");
            assertThat(invoice.getPenaltyAmount()).as("round " + round + ": the penalty").isEqualByComparingTo("500");
        }
    }

    @Test
    void theOverdueSweepAndAPaymentAtTheSameTimeCannotUndoEachOther() throws Exception {
        for (int round = 0; round < 5; round++) {
            UUID id = tenantWithInvoice("10000").invoiceId();

            runTogether(
                () -> {
                    paymentService.recordManualPayment(id, new BigDecimal("10000"), PaymentMethod.CASH, "RACE");
                    return null;
                },
                () -> {
                    invoiceService.markOverdueInvoices(LocalDate.of(2099, 1, 1));
                    return null;
                });

            Invoice invoice = reload(id);
            assertThat(invoice.getAmountPaid()).as("round " + round + ": amount paid").isEqualByComparingTo("10000");
            assertThat(invoice.getStatus()).as("round " + round + ": status").isEqualTo(InvoiceStatus.PAID);
        }
    }

    private Invoice reload(UUID id) {
        return invoiceRepository.findById(id).orElseThrow();
    }

    /** Starts both tasks at the same moment and waits for both. Any failure fails the test. */
    private void runTogether(Callable<Void> first, Callable<Void> second) throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Void> a = pool.submit(() -> {
                go.await();
                return first.call();
            });
            Future<Void> b = pool.submit(() -> {
                go.await();
                return second.call();
            });
            go.countDown();
            a.get(30, TimeUnit.SECONDS);
            b.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }
}
