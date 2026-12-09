package com.kasa.estate_management.payment;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.billing.model.Invoice;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ReceiptAndStatementApiTest extends ApiTestSupport {

    @Autowired private PaymentService paymentService;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private InvoiceRepository invoiceRepository;

    @Test
    void aReceiptShowsWhatWasPaidAndWhatIsStillOwed() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture tenant = tenantWithInvoice("10000");
        Payment payment = paymentService.recordManualPayment(
            tenant.invoiceId(), new BigDecimal("4000"), PaymentMethod.CASH, "CASH-" + shortId());

        Response receipt = api().send("GET", "/api/v1/payments/ledger/" + payment.getId() + "/receipt",
            accountant.token(), null);

        assertThat(receipt.status()).isEqualTo(200);
        assertThat(receipt.field("receiptNumber")).matches("R\\d{6,}");
        assertThat(receipt.body())
            .contains("\"tenantName\":\"Test Tenant\"")
            .contains("\"unitNumber\":\"U1\"")
            .contains("\"amount\":4000")
            .contains("\"method\":\"CASH\"")
            .contains("\"invoiceTotal\":10000")
            .contains("\"invoicePaid\":4000")
            .contains("\"invoiceBalance\":6000")
            .contains("\"companyName\":\"Kasa Estate\"");
    }

    @Test
    void receiptNumbersKeepGoingUp() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture tenant = tenantWithInvoice("10000");
        Payment first = paymentService.recordManualPayment(tenant.invoiceId(), new BigDecimal("1000"), PaymentMethod.BANK, "A");
        Payment second = paymentService.recordManualPayment(tenant.invoiceId(), new BigDecimal("1000"), PaymentMethod.BANK, "B");

        long one = number(api().send("GET", "/api/v1/payments/ledger/" + first.getId() + "/receipt", accountant.token(), null));
        long two = number(api().send("GET", "/api/v1/payments/ledger/" + second.getId() + "/receipt", accountant.token(), null));

        assertThat(two).isGreaterThan(one);
    }

    @Test
    void moneyThatWasNotAppliedHasNoReceipt() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture tenant = tenantWithInvoice("4000");
        UUID unapplied = underpaid(tenant.invoiceId());

        Response refused = api().send("GET", "/api/v1/payments/ledger/" + unapplied + "/receipt", accountant.token(), null);

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("No receipt is available");
        assertThat(api().send("GET", "/api/v1/payments/ledger/" + UUID.randomUUID() + "/receipt",
            accountant.token(), null).body()).contains("Payment not found");
    }

    @Test
    void staffReceiptsAreForAccountantsAndAdministratorsOnly() {
        TenantFixture tenant = tenantWithInvoice("10000");
        Payment payment = paymentService.recordManualPayment(tenant.invoiceId(), new BigDecimal("1000"), PaymentMethod.CASH, "X");
        String path = "/api/v1/payments/ledger/" + payment.getId() + "/receipt";

        for (String token : new String[] {null, staff(Role.PROPERTY_MANAGER).token(), staff(Role.CARETAKER).token(), tenant.token()}) {
            assertThat(api().send("GET", path, token, null).status()).isEqualTo(403);
        }
        assertThat(api().send("GET", path, staff(Role.ADMIN).token(), null).status()).isEqualTo(200);
        assertThat(api().send("GET", path, staff(Role.ACCOUNTANT).token(), null).status()).isEqualTo(200);
    }

    @Test
    void aTenantSeesAndOpensOnlyTheirOwnReceipts() {
        TenantFixture mine = tenantWithInvoice("10000");
        TenantFixture other = tenantWithInvoice("10000");
        Payment own = paymentService.recordManualPayment(mine.invoiceId(), new BigDecimal("2000"), PaymentMethod.CASH, "OWN");
        Payment theirs = paymentService.recordManualPayment(other.invoiceId(), new BigDecimal("3000"), PaymentMethod.CASH, "THEIRS");

        Response list = api().send("GET", "/api/v1/me/payments", mine.token(), null);
        assertThat(list.status()).isEqualTo(200);
        assertThat(list.body()).contains(own.getId().toString()).doesNotContain(theirs.getId().toString());

        assertThat(api().send("GET", "/api/v1/me/payments/" + own.getId() + "/receipt", mine.token(), null).status())
            .isEqualTo(200);

        Response someoneElses = api().send("GET", "/api/v1/me/payments/" + theirs.getId() + "/receipt", mine.token(), null);
        Response missing = api().send("GET", "/api/v1/me/payments/" + UUID.randomUUID() + "/receipt", mine.token(), null);
        assertThat(someoneElses.status()).isEqualTo(400);
        assertThat(someoneElses.body()).contains("Payment not found");
        assertThat(missing.status()).isEqualTo(400);
        assertThat(missing.body()).contains("Payment not found");

        assertThat(api().send("GET", "/api/v1/me/payments", staff(Role.ADMIN).token(), null).status()).isEqualTo(403);
        assertThat(api().send("GET", "/api/v1/me/payments", null, null).status()).isEqualTo(403);
    }

    @Test
    void aStatementListsChargesAndAppliedPaymentsWithARunningBalanceAndIgnoresAnythingUnapplied() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture tenant = tenantWithInvoice("10000");
        paymentService.recordManualPayment(tenant.invoiceId(), new BigDecimal("4000"), PaymentMethod.CASH, "S1");
        pendingMpesa(tenant.invoiceId(), "1000"); // an unanswered prompt is not money

        Response statement = api().send("GET", "/api/v1/tenants/" + tenant.tenantId() + "/statement",
            accountant.token(), null);

        assertThat(statement.status()).isEqualTo(200);
        String body = statement.body();
        assertThat(body)
            .contains("\"tenantName\":\"Test Tenant\"")
            .contains("\"openingBalance\":0")
            .contains("\"totalCharges\":10000")
            .contains("\"totalPayments\":4000")
            .contains("\"closingBalance\":6000")
            .contains("Invoice for November 2026")
            .contains("Payment received (Cash, ref S1)")
            .doesNotContain("M-Pesa");
        assertThat(body.indexOf("Invoice for November 2026")).isLessThan(body.indexOf("Payment received"));

        // a tenant reads the same figures from their own endpoint
        Response own = api().send("GET", "/api/v1/me/statement", tenant.token(), null);
        assertThat(own.status()).isEqualTo(200);
        assertThat(own.body()).contains("\"closingBalance\":6000");
    }

    @Test
    void aStatementCanBeLimitedToADateRangeAndBadRangesAreRefused() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture tenant = tenantWithInvoice("10000");
        paymentService.recordManualPayment(tenant.invoiceId(), new BigDecimal("4000"), PaymentMethod.CASH, "R1");
        String path = "/api/v1/tenants/" + tenant.tenantId() + "/statement";

        Response later = api().send("GET", path + "?from=2099-01-01", accountant.token(), null);
        assertThat(later.body()).contains("\"openingBalance\":6000").contains("\"lines\":[]").contains("\"closingBalance\":6000");

        Response earlier = api().send("GET", path + "?to=2000-01-01", accountant.token(), null);
        assertThat(earlier.body()).contains("\"openingBalance\":0").contains("\"lines\":[]").contains("\"closingBalance\":0");

        assertThat(api().send("GET", path + "?from=2099-02-01&to=2099-01-01", accountant.token(), null).body())
            .contains("before the start date");
        assertThat(api().send("GET", path + "?from=banana", accountant.token(), null).status()).isEqualTo(400);
        assertThat(api().send("GET", "/api/v1/tenants/" + UUID.randomUUID() + "/statement", accountant.token(), null).body())
            .contains("Tenant not found");

        assertThat(api().send("GET", path, staff(Role.PROPERTY_MANAGER).token(), null).status()).isEqualTo(200);
        assertThat(api().send("GET", path, staff(Role.CARETAKER).token(), null).status()).isEqualTo(403);
        assertThat(api().send("GET", path, tenant.token(), null).status()).isEqualTo(403);
        assertThat(api().send("GET", path, null, null).status()).isEqualTo(403);
    }

    private long number(Response receipt) {
        assertThat(receipt.status()).isEqualTo(200);
        return Long.parseLong(receipt.field("receiptNumber").substring(1));
    }

    /** An M-Pesa payment of 3000 reported for a 4000 prompt, so it lands in the reconciliation queue. */
    private UUID underpaid(UUID invoiceId) {
        String checkout = pendingMpesa(invoiceId, "4000");
        paymentService.handleMpesaCallback(checkout, 0, "ok", new BigDecimal("3000"), "RCPT" + shortId().toUpperCase());
        return paymentRepository.findByCheckoutRequestId(checkout).orElseThrow().getId();
    }

    private String pendingMpesa(UUID invoiceId, String amount) {
        Invoice invoice = invoiceRepository.findById(invoiceId).orElseThrow();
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
}
