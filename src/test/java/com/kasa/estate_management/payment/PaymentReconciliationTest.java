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
import java.time.LocalDate;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentReconciliationTest extends ApiTestSupport {

    private static final Pattern COUNT = Pattern.compile("\"count\":(\\d+)");

    @Autowired private PaymentService paymentService;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private InvoiceRepository invoiceRepository;

    private record Held(UUID paymentId, String receipt) {}

    @Test
    void aCallbackWithTheWrongAmountLandsInTheQueueWithTheAmountReallyReceived() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture tenant = tenantWithInvoice("4000");
        Held held = underpaid(tenant.invoiceId(), "4000", "3000");

        Response queue = api().send("GET", "/api/v1/payments/ledger?attention=true&q=" + held.receipt(),
            accountant.token(), null);
        assertThat(queue.status()).isEqualTo(200);
        assertThat(queue.body())
            .contains(held.paymentId().toString())
            .contains("\"needsReconciliation\":true")
            .contains("\"receivedAmount\":3000");

        Response count = api().send("GET", "/api/v1/payments/ledger/attention-count", accountant.token(), null);
        Matcher matcher = COUNT.matcher(count.body());
        assertThat(matcher.find()).isTrue();
        assertThat(Long.parseLong(matcher.group(1))).isGreaterThanOrEqualTo(1);

        assertThat(reload(tenant.invoiceId()).getAmountPaid()).isEqualByComparingTo("0");
    }

    @Test
    void reconcilingAppliesTheReceivedAmountToTheChosenInvoiceExactlyOnce() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture tenant = tenantWithInvoice("4000");
        Held held = underpaid(tenant.invoiceId(), "4000", "3000");
        String path = "/api/v1/payments/ledger/" + held.paymentId() + "/reconcile";
        String body = "{\"invoiceId\":\"" + tenant.invoiceId() + "\",\"note\":\"Tenant confirmed by phone\"}";

        Response done = api().send("POST", path, accountant.token(), body);
        assertThat(done.status()).isEqualTo(200);
        assertThat(done.body())
            .contains("\"needsReconciliation\":false")
            .contains("\"amount\":3000")
            .contains("Tenant confirmed by phone");

        Invoice invoice = reload(tenant.invoiceId());
        assertThat(invoice.getAmountPaid()).isEqualByComparingTo("3000");
        assertThat(invoice.getStatus()).isEqualTo(InvoiceStatus.PARTIALLY_PAID);

        Response again = api().send("POST", path, accountant.token(), body);
        assertThat(again.status()).isEqualTo(400);
        assertThat(again.body()).contains("does not need reconciliation");
        assertThat(reload(tenant.invoiceId()).getAmountPaid()).isEqualByComparingTo("3000");

        assertThat(auditCount(tenant.invoiceId(), "PAYMENT_RECONCILED")).isEqualTo(1);
        assertThat(api().send("GET", "/api/v1/payments/ledger?attention=true&q=" + held.receipt(),
            accountant.token(), null).body()).isEqualTo("[]");
    }

    @Test
    void aPaymentCanOnlyBeAppliedToAnInvoiceOfTheSameTenant() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture owner = tenantWithInvoice("4000");
        TenantFixture stranger = tenantWithInvoice("4000");
        Held held = underpaid(owner.invoiceId(), "4000", "3000");

        Response refused = api().send("POST", "/api/v1/payments/ledger/" + held.paymentId() + "/reconcile",
            accountant.token(), "{\"invoiceId\":\"" + stranger.invoiceId() + "\"}");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("same tenant");
        assertThat(reload(stranger.invoiceId()).getAmountPaid()).isEqualByComparingTo("0");
        assertThat(needsReconciliation(held.paymentId())).isTrue();
    }

    @Test
    void anInvoiceThatCannotTakeTheFullAmountIsRefusedAndNothingChanges() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture tenant = tenantWithInvoice("4000");
        Held held = underpaid(tenant.invoiceId(), "4000", "5000"); // 5000 arrived for a 4000 invoice

        Response refused = api().send("POST", "/api/v1/payments/ledger/" + held.paymentId() + "/reconcile",
            accountant.token(), "{\"invoiceId\":\"" + tenant.invoiceId() + "\"}");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("exceeds the outstanding balance");
        assertThat(reload(tenant.invoiceId()).getAmountPaid()).isEqualByComparingTo("0");
        assertThat(needsReconciliation(held.paymentId())).isTrue();
        assertThat(auditCount(tenant.invoiceId(), "PAYMENT_RECONCILED")).isZero();
    }

    @Test
    void handlingAPaymentOutsideTheSystemNeedsANoteAndLeavesTheInvoiceAlone() {
        Staff admin = staff(Role.ADMIN);
        TenantFixture tenant = tenantWithInvoice("4000");
        Held held = underpaid(tenant.invoiceId(), "4000", "3000");
        String path = "/api/v1/payments/ledger/" + held.paymentId() + "/resolve";

        assertThat(api().send("POST", path, admin.token(), "{\"note\":\"\"}").status()).isEqualTo(400);
        assertThat(api().send("POST", path, admin.token(), "{}").status()).isEqualTo(400);
        assertThat(needsReconciliation(held.paymentId())).isTrue();

        Response done = api().send("POST", path, admin.token(), "{\"note\":\"Refunded to the tenant by M-Pesa\"}");
        assertThat(done.status()).isEqualTo(200);
        assertThat(done.body()).contains("\"needsReconciliation\":false").contains("Refunded to the tenant");

        assertThat(reload(tenant.invoiceId()).getAmountPaid()).isEqualByComparingTo("0");
        assertThat(auditCount(tenant.invoiceId(), "PAYMENT_RESOLVED_MANUALLY")).isEqualTo(1);
        assertThat(api().send("GET", "/api/v1/payments/ledger?attention=true&q=" + held.receipt(),
            admin.token(), null).body()).isEqualTo("[]");
        assertThat(api().send("POST", path, admin.token(), "{\"note\":\"again\"}").status()).isEqualTo(400);
    }

    @Test
    void onlyAccountantsAndAdministratorsCanSeeOrResolvePayments() {
        TenantFixture tenant = tenantWithInvoice("4000");
        Held held = underpaid(tenant.invoiceId(), "4000", "3000");
        String one = "/api/v1/payments/ledger/" + held.paymentId();
        String body = "{\"invoiceId\":\"" + tenant.invoiceId() + "\",\"note\":\"x\"}";

        String[] outsiders = {null, staff(Role.PROPERTY_MANAGER).token(), staff(Role.CARETAKER).token(),
            tenantWithInvoice("1000").token()};
        for (String token : outsiders) {
            assertThat(api().send("GET", "/api/v1/payments/ledger", token, null).status()).isEqualTo(403);
            assertThat(api().send("GET", "/api/v1/payments/ledger/attention-count", token, null).status()).isEqualTo(403);
            assertThat(api().send("GET", one + "/candidate-invoices", token, null).status()).isEqualTo(403);
            assertThat(api().send("POST", one + "/reconcile", token, body).status()).isEqualTo(403);
            assertThat(api().send("POST", one + "/resolve", token, "{\"note\":\"x\"}").status()).isEqualTo(403);
        }

        assertThat(api().send("GET", "/api/v1/payments/ledger", staff(Role.ACCOUNTANT).token(), null).status()).isEqualTo(200);
        assertThat(api().send("GET", "/api/v1/payments/ledger", staff(Role.ADMIN).token(), null).status()).isEqualTo(200);
        assertThat(needsReconciliation(held.paymentId())).isTrue();
    }

    @Test
    void theChoiceOfInvoicesHoldsOnlyTheSameTenantsOpenInvoices() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture owner = tenantWithInvoice("4000");
        TenantFixture stranger = tenantWithInvoice("4000");
        UUID december = invoiceService.generateInvoice(owner.leaseId(), LocalDate.of(2026, 12, 1), null).getId();
        Held held = underpaid(owner.invoiceId(), "4000", "3000");

        Response candidates = api().send("GET", "/api/v1/payments/ledger/" + held.paymentId() + "/candidate-invoices",
            accountant.token(), null);

        assertThat(candidates.status()).isEqualTo(200);
        assertThat(candidates.body())
            .contains(owner.invoiceId().toString())
            .contains(december.toString())
            .doesNotContain(stranger.invoiceId().toString());

        Response missing = api().send("GET", "/api/v1/payments/ledger/" + UUID.randomUUID() + "/candidate-invoices",
            accountant.token(), null);
        assertThat(missing.status()).isEqualTo(400);
        assertThat(missing.body()).contains("Payment not found");
    }

    @Test
    void anMpesaPromptWithNoAnswerAfterFifteenMinutesNeedsAttentionButAFreshOneDoesNot() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture tenant = tenantWithInvoice("4000");
        String oldCheckout = pendingMpesa(tenant.invoiceId(), "1000");
        String freshCheckout = pendingMpesa(tenant.invoiceId(), "1000");
        jdbc().sql("UPDATE payments SET created_at = now() - interval '30 minutes' WHERE checkout_request_id = :c")
            .param("c", oldCheckout)
            .update();
        UUID oldId = paymentRepository.findByCheckoutRequestId(oldCheckout).orElseThrow().getId();
        UUID freshId = paymentRepository.findByCheckoutRequestId(freshCheckout).orElseThrow().getId();

        Response queue = api().send("GET", "/api/v1/payments/ledger?attention=true&limit=300", accountant.token(), null);

        assertThat(queue.body()).contains(oldId.toString()).doesNotContain(freshId.toString());
        assertThat(queue.body()).contains("\"stuck\":true");
    }

    @Test
    void theLedgerFiltersByMethodStatusDateAndSearchAndPages() {
        Staff accountant = staff(Role.ACCOUNTANT);
        String tag = shortId();
        TenantFixture tenant = tenantWithInvoice("10000");
        paymentService.recordManualPayment(tenant.invoiceId(), new BigDecimal("4000"), PaymentMethod.CASH, "REF-" + tag);
        paymentService.recordManualPayment(tenant.invoiceId(), new BigDecimal("1000"), PaymentMethod.BANK, "SLIP-" + tag);
        String base = "/api/v1/payments/ledger?q=" + tag;

        var all = api().getPaged(base, accountant.token());
        assertThat(all.status()).isEqualTo(200);
        assertThat(all.total()).isEqualTo(2);
        assertThat(all.body()).contains("\"tenantName\":\"Test Tenant\"").contains("\"unitNumber\":\"U1\"");

        assertThat(api().getPaged(base + "&method=CASH", accountant.token()).total()).isEqualTo(1);
        assertThat(api().getPaged(base + "&method=MPESA", accountant.token()).total()).isZero();
        assertThat(api().getPaged(base + "&status=SUCCESS", accountant.token()).total()).isEqualTo(2);
        assertThat(api().getPaged(base + "&status=FAILED", accountant.token()).total()).isZero();

        var page = api().getPaged(base + "&limit=1", accountant.token());
        assertThat(page.total()).isEqualTo(2);
        assertThat(page.body().split("needsReconciliation", -1).length - 1).isEqualTo(1);

        String today = LocalDate.now(java.time.ZoneId.of("Africa/Nairobi")).toString();
        assertThat(api().getPaged(base + "&from=" + today + "&to=" + today, accountant.token()).total()).isEqualTo(2);
        assertThat(api().getPaged(base + "&to=2000-01-01", accountant.token()).total()).isZero();
        assertThat(api().getPaged(base + "&status=BANANA", accountant.token()).status()).isEqualTo(400);
    }

    /** An M-Pesa prompt for {@code requested}, answered by a callback that reports {@code received}. */
    private Held underpaid(UUID invoiceId, String requested, String received) {
        String checkout = pendingMpesa(invoiceId, requested);
        String receipt = "RCPT" + shortId().toUpperCase();
        paymentService.handleMpesaCallback(checkout, 0, "ok", new BigDecimal(received), receipt);
        return new Held(paymentRepository.findByCheckoutRequestId(checkout).orElseThrow().getId(), receipt);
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

    private Invoice reload(UUID invoiceId) {
        return invoiceRepository.findById(invoiceId).orElseThrow();
    }

    private boolean needsReconciliation(UUID paymentId) {
        return jdbc().sql("SELECT needs_reconciliation FROM payments WHERE id = :id")
            .param("id", paymentId)
            .query(Boolean.class)
            .single();
    }

    private long auditCount(UUID invoiceId, String action) {
        return jdbc().sql("SELECT count(*) FROM audit_log WHERE entity_id = :id AND action = :action")
            .param("id", invoiceId.toString())
            .param("action", action)
            .query(Long.class)
            .single();
    }
}
