package com.kasa.estate_management.payment;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.billing.model.Invoice;
import com.kasa.estate_management.billing.model.InvoiceStatus;
import com.kasa.estate_management.billing.repository.InvoiceRepository;
import com.kasa.estate_management.payment.model.Payment;
import com.kasa.estate_management.payment.model.PaymentMethod;
import com.kasa.estate_management.payment.model.PaymentStatus;
import com.kasa.estate_management.payment.repository.PaymentRepository;
import com.kasa.estate_management.payment.service.PaymentService;
import com.kasa.estate_management.support.ApiTestSupport;
import com.kasa.estate_management.support.TestApi.Response;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class MpesaStatusQueryTest extends ApiTestSupport {

    @Autowired private PaymentService paymentService;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private InvoiceRepository invoiceRepository;

    @Test
    void aPromptConfirmedByTheStatusQueryIsAppliedOnceWithNoReceiptNumberYet() {
        TenantFixture tenant = tenantWithInvoice("4000");
        String checkout = pendingMpesa(tenant.invoiceId(), "4000");

        paymentService.confirmFromStatusQuery(checkout);
        paymentService.confirmFromStatusQuery(checkout); // a second call changes nothing

        Invoice invoice = reload(tenant.invoiceId());
        assertThat(invoice.getAmountPaid()).isEqualByComparingTo("4000");
        assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.PAID);

        Payment payment = paymentRepository.findByCheckoutRequestId(checkout).orElseThrow();
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCESS);
        assertThat(payment.getMpesaReceiptNumber()).isNull();
        assertThat(payment.getResultDescription()).contains("status query");
        assertThat(needsReconciliation(payment.getId())).isFalse();
        assertThat(receivedAmount(payment.getId())).isEqualByComparingTo("4000");
        assertThat(auditCount(tenant.invoiceId(), "MPESA_PAYMENT_CONFIRMED")).isEqualTo(1);
    }

    @Test
    void ifTheInvoiceCanNoLongerTakeTheMoneyItGoesToTheReconciliationQueue() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture tenant = tenantWithInvoice("4000");
        String checkout = pendingMpesa(tenant.invoiceId(), "4000");
        // meanwhile the tenant paid 3000 another way, so only 1000 is still owed
        paymentService.recordManualPayment(tenant.invoiceId(), new BigDecimal("3000"), PaymentMethod.CASH, "OTHER");

        paymentService.confirmFromStatusQuery(checkout);

        assertThat(reload(tenant.invoiceId()).getAmountPaid()).isEqualByComparingTo("3000");
        Payment payment = paymentRepository.findByCheckoutRequestId(checkout).orElseThrow();
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCESS);
        assertThat(needsReconciliation(payment.getId())).isTrue();
        assertThat(auditCount(tenant.invoiceId(), "MPESA_NEEDS_RECONCILIATION")).isEqualTo(1);

        Response queue = api().send("GET", "/api/v1/payments/ledger?attention=true&limit=300", accountant.token(), null);
        assertThat(queue.body()).contains(payment.getId().toString());
    }

    @Test
    void aLateCallbackAddsTheMissingReceiptNumberOnceAndNeverAppliesTheMoneyTwice() {
        TenantFixture tenant = tenantWithInvoice("4000");
        String checkout = pendingMpesa(tenant.invoiceId(), "4000");
        paymentService.confirmFromStatusQuery(checkout);

        String receipt = "RCPT" + shortId().toUpperCase();
        paymentService.handleMpesaCallback(checkout, 0, "ok", new BigDecimal("4000"), receipt);
        paymentService.handleMpesaCallback(checkout, 0, "ok", new BigDecimal("4000"), "OTHER" + shortId().toUpperCase());

        Payment payment = paymentRepository.findByCheckoutRequestId(checkout).orElseThrow();
        assertThat(payment.getMpesaReceiptNumber()).isEqualTo(receipt);
        assertThat(reload(tenant.invoiceId()).getAmountPaid()).isEqualByComparingTo("4000");
        // one entry for the confirmation, one for the receipt that arrived later
        assertThat(auditCount(tenant.invoiceId(), "MPESA_PAYMENT_CONFIRMED")).isEqualTo(2);
    }

    @Test
    void onlyPromptsInTheRightWindowThatHaveNotBeenOverCheckedAreDueForACheck() {
        TenantFixture tenant = tenantWithInvoice("4000");
        String due = pendingMpesa(tenant.invoiceId(), "1000");
        String tooFresh = pendingMpesa(tenant.invoiceId(), "1000");
        String tooOld = pendingMpesa(tenant.invoiceId(), "1000");
        String overChecked = pendingMpesa(tenant.invoiceId(), "1000");
        String justChecked = pendingMpesa(tenant.invoiceId(), "1000");
        String alreadySettled = pendingMpesa(tenant.invoiceId(), "1000");
        age(due, "10 minutes");
        age(tooFresh, "1 minute");
        age(tooOld, "30 hours");
        age(overChecked, "10 minutes");
        age(justChecked, "10 minutes");
        age(alreadySettled, "10 minutes");
        jdbc().sql("UPDATE payments SET check_attempts = 6 WHERE checkout_request_id = :c").param("c", overChecked).update();
        jdbc().sql("UPDATE payments SET last_checked_at = now() WHERE checkout_request_id = :c").param("c", justChecked).update();
        jdbc().sql("UPDATE payments SET status = 'FAILED' WHERE checkout_request_id = :c").param("c", alreadySettled).update();

        List<UUID> ids = paymentService.paymentsDueForStatusCheck(500);

        assertThat(ids).contains(idOf(due));
        assertThat(ids).doesNotContain(idOf(tooFresh), idOf(tooOld), idOf(overChecked), idOf(justChecked), idOf(alreadySettled));
        assertThat(paymentService.paymentsDueForStatusCheck(1)).hasSizeLessThanOrEqualTo(1);
    }

    @Test
    void everyCheckIsCounted() {
        TenantFixture tenant = tenantWithInvoice("4000");
        String checkout = pendingMpesa(tenant.invoiceId(), "1000");
        UUID id = idOf(checkout);

        assertThat(paymentService.pendingMpesaCheckoutId(id)).contains(checkout);
        paymentService.recordStatusCheck(id);
        paymentService.recordStatusCheck(id);

        assertThat(jdbc().sql("SELECT check_attempts FROM payments WHERE id = :id").param("id", id)
            .query(Integer.class).single()).isEqualTo(2);
        assertThat(jdbc().sql("SELECT last_checked_at IS NOT NULL FROM payments WHERE id = :id").param("id", id)
            .query(Boolean.class).single()).isTrue();

        paymentService.confirmFromStatusQuery(checkout);
        assertThat(paymentService.pendingMpesaCheckoutId(id)).isEmpty();
    }

    @Test
    void theCheckNowButtonRefusesWhatIsNotWaitingAndExplainsWhenMpesaIsNotSetUp() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture tenant = tenantWithInvoice("4000");
        String checkout = pendingMpesa(tenant.invoiceId(), "1000");
        age(checkout, "30 minutes");
        UUID waiting = idOf(checkout);
        Payment cash = paymentService.recordManualPayment(tenant.invoiceId(), new BigDecimal("500"), PaymentMethod.CASH, "C");

        // the test settings leave M-Pesa unconfigured, so a real check cannot be made
        Response unavailable = api().send("POST", "/api/v1/payments/ledger/" + waiting + "/check", accountant.token(), null);
        assertThat(unavailable.status()).isEqualTo(503);
        assertThat(unavailable.body()).contains("not configured");

        Response notWaiting = api().send("POST", "/api/v1/payments/ledger/" + cash.getId() + "/check", accountant.token(), null);
        assertThat(notWaiting.status()).isEqualTo(400);
        assertThat(notWaiting.body()).contains("not waiting for M-Pesa");

        assertThat(api().send("POST", "/api/v1/payments/ledger/" + UUID.randomUUID() + "/check", accountant.token(), null)
            .body()).contains("Payment not found");

        for (String token : new String[] {null, staff(Role.PROPERTY_MANAGER).token(), staff(Role.CARETAKER).token(),
            tenantWithInvoice("1000").token()}) {
            assertThat(api().send("POST", "/api/v1/payments/ledger/" + waiting + "/check", token, null).status()).isEqualTo(403);
        }

        Response list = api().send("GET", "/api/v1/payments/ledger?attention=true&limit=300", accountant.token(), null);
        assertThat(list.body()).contains(waiting.toString()).contains("\"checkAttempts\":");
    }

    private String pendingMpesa(UUID invoiceId, String amount) {
        Invoice invoice = reload(invoiceId);
        String checkout = "ws_CO_TEST_" + UUID.randomUUID();
        paymentRepository.save(Payment.builder()
            .invoice(invoice)
            .amount(new BigDecimal(amount))
            .method(PaymentMethod.MPESA)
            .status(PaymentStatus.PENDING)
            .phoneNumber("0712345678")
            .checkoutRequestId(checkout)
            .build());
        return checkout;
    }

    private void age(String checkout, String interval) {
        jdbc().sql("UPDATE payments SET created_at = now() - CAST(:i AS interval) WHERE checkout_request_id = :c")
            .param("i", interval)
            .param("c", checkout)
            .update();
    }

    private UUID idOf(String checkout) {
        return paymentRepository.findByCheckoutRequestId(checkout).orElseThrow().getId();
    }

    private Invoice reload(UUID invoiceId) {
        return invoiceRepository.findById(invoiceId).orElseThrow();
    }

    private boolean needsReconciliation(UUID paymentId) {
        return jdbc().sql("SELECT needs_reconciliation FROM payments WHERE id = :id")
            .param("id", paymentId).query(Boolean.class).single();
    }

    private BigDecimal receivedAmount(UUID paymentId) {
        return jdbc().sql("SELECT received_amount FROM payments WHERE id = :id")
            .param("id", paymentId).query(BigDecimal.class).single();
    }

    private long auditCount(UUID invoiceId, String action) {
        return jdbc().sql("SELECT count(*) FROM audit_log WHERE entity_id = :id AND action = :action")
            .param("id", invoiceId.toString())
            .param("action", action)
            .query(Long.class)
            .single();
    }
}
