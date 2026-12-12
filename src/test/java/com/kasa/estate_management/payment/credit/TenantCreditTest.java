package com.kasa.estate_management.payment.credit;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.billing.model.Invoice;
import com.kasa.estate_management.billing.model.InvoiceStatus;
import com.kasa.estate_management.billing.repository.InvoiceRepository;
import com.kasa.estate_management.support.ApiTestSupport;
import com.kasa.estate_management.support.TestApi.Response;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class TenantCreditTest extends ApiTestSupport {

    private static final String SECRET = "test-callback-secret";

    @Autowired private CreditService credit;
    @Autowired private InvoiceRepository invoiceRepository;

    @Test
    void anOverpaymentCanBeHeldAsCreditForTheTenantAndOnlyOnce() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture tenant = tenantWithInvoice("10000");
        String trans = overpay(tenant, "15000"); // 10000 applied, 5000 waiting
        String path = "/api/v1/payments/credit/c2b/" + c2bId(trans);

        Response held = api().send("POST", path, accountant.token(), "{\"note\":\"Tenant will use it next month\"}");

        assertThat(held.status()).isEqualTo(200);
        assertThat(held.body()).contains("\"balance\":5000").contains("\"applied\":0");
        assertThat(balanceOf(tenant.tenantId())).isEqualByComparingTo("5000");
        assertThat(c2bStatus(trans)).isEqualTo("RESOLVED");
        assertThat(entries(tenant.tenantId(), "OVERPAYMENT")).isEqualTo(1);
        assertThat(auditCount(tenant.tenantId(), "CREDIT_ADDED")).isEqualTo(1);

        Response again = api().send("POST", path, accountant.token(), "{}");
        assertThat(again.status()).isEqualTo(400);
        assertThat(again.body()).contains("already been dealt with");
        assertThat(balanceOf(tenant.tenantId())).isEqualByComparingTo("5000");
    }

    @Test
    void aPaymentThatWasNotMatchedNeedsATenantAndANoteAndThenPaysTheirUnpaidInvoiceAtOnce() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture tenant = tenantWithInvoice("10000");
        String trans = newTransId();
        confirm(trans, "4000", "000000", "254700000011"); // no tenancy has this code
        assertThat(c2bStatus(trans)).isEqualTo("UNMATCHED");
        String path = "/api/v1/payments/credit/c2b/" + c2bId(trans);

        Response noTenant = api().send("POST", path, accountant.token(), "{}");
        assertThat(noTenant.status()).isEqualTo(400);
        assertThat(noTenant.body()).contains("Choose the tenant");

        Response noNote = api().send("POST", path, accountant.token(), "{\"tenantId\":\"" + tenant.tenantId() + "\"}");
        assertThat(noNote.status()).isEqualTo(400);
        assertThat(noNote.body()).contains("note is required");
        assertThat(c2bStatus(trans)).isEqualTo("UNMATCHED");

        Response done = api().send("POST", path, accountant.token(),
            "{\"tenantId\":\"" + tenant.tenantId() + "\",\"note\":\"Payer phoned; this is the tenant's money\"}");

        assertThat(done.status()).isEqualTo(200);
        assertThat(done.body()).contains("\"applied\":4000").contains("\"balance\":0");
        assertThat(paidOn(tenant.invoiceId())).isEqualByComparingTo("4000");
        assertThat(methodPayments(tenant.invoiceId(), "CREDIT")).isEqualTo(1);
    }

    @Test
    void aPaymentMatchedToOneTenantCannotBeHeldForAnother() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture owner = tenantWithInvoice("10000");
        TenantFixture stranger = tenantWithInvoice("10000");
        String trans = overpay(owner, "13000");

        Response refused = api().send("POST", "/api/v1/payments/credit/c2b/" + c2bId(trans), accountant.token(),
            "{\"tenantId\":\"" + stranger.tenantId() + "\"}");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("same tenant");
        assertThat(balanceOf(stranger.tenantId())).isEqualByComparingTo("0");
        assertThat(c2bStatus(trans)).isEqualTo("PARTIAL");
    }

    @Test
    void creditPaysTheOldestInvoiceFirstAndWhatIsLeftGoesToTheNext() {
        TenantFixture tenant = tenantWithInvoice("10000");
        UUID december = invoiceService.generateInvoice(tenant.leaseId(), LocalDate.of(2026, 12, 1), null).getId();
        addCredit(tenant.tenantId(), "12000");

        CreditDtos.CreditState state = credit.applyNow(tenant.tenantId());

        assertThat(state.applied()).isEqualByComparingTo("12000");
        assertThat(state.balance()).isEqualByComparingTo("0");
        assertThat(paidOn(tenant.invoiceId())).isEqualByComparingTo("10000");
        assertThat(invoice(tenant.invoiceId()).getStatus()).isEqualTo(InvoiceStatus.PAID);
        assertThat(paidOn(december)).isEqualByComparingTo("2000");
        assertThat(methodPayments(tenant.invoiceId(), "CREDIT")).isEqualTo(1);
        assertThat(methodPayments(december, "CREDIT")).isEqualTo(1);
        assertThat(entries(tenant.tenantId(), "APPLIED")).isEqualTo(2);
        assertThat(auditCount(tenant.tenantId(), "CREDIT_APPLIED")).isEqualTo(1);
    }

    @Test
    void creditAppliedToANewInvoiceShowsOnTheStatementAndRunningTheJobAgainChangesNothing() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture tenant = tenantWithInvoice("10000");
        String trans = overpay(tenant, "15000");
        api().send("POST", "/api/v1/payments/credit/c2b/" + c2bId(trans), accountant.token(), "{}");
        assertThat(balanceOf(tenant.tenantId())).isEqualByComparingTo("5000");

        UUID december = invoiceService.generateInvoice(tenant.leaseId(), LocalDate.of(2026, 12, 1), null).getId();
        credit.applyAll();

        assertThat(paidOn(december)).isEqualByComparingTo("5000");
        assertThat(invoice(december).getStatus()).isEqualTo(InvoiceStatus.PARTIALLY_PAID);
        assertThat(balanceOf(tenant.tenantId())).isEqualByComparingTo("0");

        credit.applyAll();
        assertThat(paidOn(december)).isEqualByComparingTo("5000");
        assertThat(entries(tenant.tenantId(), "APPLIED")).isEqualTo(1);

        Response statement = api().send("GET", "/api/v1/tenants/" + tenant.tenantId() + "/statement", accountant.token(), null);
        assertThat(statement.body()).contains("Payment received (Credit balance)");
    }

    @Test
    void creditLeftOverAfterEveryInvoiceIsPaidStaysAsABalance() {
        TenantFixture tenant = tenantWithInvoice("10000");
        addCredit(tenant.tenantId(), "25000");

        CreditDtos.CreditState state = credit.applyNow(tenant.tenantId());

        assertThat(state.applied()).isEqualByComparingTo("10000");
        assertThat(state.balance()).isEqualByComparingTo("15000");
        assertThat(paidOn(tenant.invoiceId())).isEqualByComparingTo("10000");
        assertThat(credit.applyNow(tenant.tenantId()).applied()).isEqualByComparingTo("0");
    }

    @Test
    void aRefundNeedsANoteAndCannotBeMoreThanTheBalance() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture tenant = tenantWithInvoice("10000");
        addCredit(tenant.tenantId(), "5000");
        String path = "/api/v1/payments/credit/tenants/" + tenant.tenantId() + "/refund";

        Response tooMuch = api().send("POST", path, accountant.token(), "{\"amount\":6000,\"note\":\"x\"}");
        assertThat(tooMuch.status()).isEqualTo(400);
        assertThat(tooMuch.body()).contains("exceeds the credit balance");
        assertThat(api().send("POST", path, accountant.token(), "{\"amount\":2000}").status()).isEqualTo(400);
        assertThat(api().send("POST", path, accountant.token(), "{\"amount\":2000,\"note\":\"\"}").status()).isEqualTo(400);
        assertThat(api().send("POST", path, accountant.token(), "{\"amount\":0,\"note\":\"x\"}").status()).isEqualTo(400);
        assertThat(balanceOf(tenant.tenantId())).isEqualByComparingTo("5000");

        Response done = api().send("POST", path, accountant.token(), "{\"amount\":2000,\"note\":\"Sent by M-Pesa, ref QXY12\"}");
        assertThat(done.status()).isEqualTo(200);
        assertThat(done.body()).contains("\"balance\":3000");
        assertThat(entries(tenant.tenantId(), "REFUNDED")).isEqualTo(1);
        assertThat(auditCount(tenant.tenantId(), "CREDIT_REFUNDED")).isEqualTo(1);
    }

    @Test
    void twoRefundsAtTheSameMomentCannotTakeMoreThanTheBalance() throws Exception {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture tenant = tenantWithInvoice("10000");
        addCredit(tenant.tenantId(), "10000");
        String path = "/api/v1/payments/credit/tenants/" + tenant.tenantId() + "/refund";

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            results.add(pool.submit(() -> {
                start.await();
                return api().send("POST", path, accountant.token(), "{\"amount\":6000,\"note\":\"race\"}").status();
            }));
        }
        start.countDown();

        int accepted = 0;
        int refused = 0;
        for (Future<Integer> result : results) {
            int status = result.get(30, TimeUnit.SECONDS);
            if (status == 200) {
                accepted++;
            } else if (status == 400) {
                refused++;
            }
        }
        pool.shutdown();

        assertThat(accepted).isEqualTo(1);
        assertThat(refused).isEqualTo(1);
        assertThat(balanceOf(tenant.tenantId())).isEqualByComparingTo("4000");
    }

    @Test
    void onlyFinanceStaffManageCreditAndATenantSeesOnlyTheirOwnBalance() {
        TenantFixture tenant = tenantWithInvoice("10000");
        addCredit(tenant.tenantId(), "700");
        UUID anyId = UUID.randomUUID();

        for (String token : new String[] {null, staff(Role.PROPERTY_MANAGER).token(), staff(Role.CARETAKER).token(), tenant.token()}) {
            assertThat(api().send("GET", "/api/v1/payments/credit", token, null).status()).isEqualTo(403);
            assertThat(api().send("GET", "/api/v1/payments/credit/tenants/" + anyId, token, null).status()).isEqualTo(403);
            assertThat(api().send("POST", "/api/v1/payments/credit/tenants/" + anyId + "/apply", token, null).status()).isEqualTo(403);
            assertThat(api().send("POST", "/api/v1/payments/credit/tenants/" + anyId + "/refund", token,
                "{\"amount\":1,\"note\":\"x\"}").status()).isEqualTo(403);
            assertThat(api().send("POST", "/api/v1/payments/credit/c2b/" + anyId, token, "{}").status()).isEqualTo(403);
        }
        assertThat(api().send("GET", "/api/v1/payments/credit", staff(Role.ACCOUNTANT).token(), null).status()).isEqualTo(200);
        assertThat(api().send("GET", "/api/v1/payments/credit", staff(Role.ADMIN).token(), null).status()).isEqualTo(200);

        Response mine = api().send("GET", "/api/v1/me/credit", tenant.token(), null);
        assertThat(mine.status()).isEqualTo(200);
        assertThat(mine.body()).contains("\"balance\":700");
        assertThat(api().send("GET", "/api/v1/me/credit", staff(Role.ADMIN).token(), null).status()).isEqualTo(403);
        assertThat(api().send("GET", "/api/v1/me/credit", null, null).status()).isEqualTo(403);
    }

    @Test
    void staffCanSeeWhoHoldsCreditApplyItNowAndReadTheHistory() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture tenant = tenantWithInvoice("10000");
        addCredit(tenant.tenantId(), "3000");

        Response holders = api().send("GET", "/api/v1/payments/credit", accountant.token(), null);
        assertThat(holders.body()).contains(tenant.tenantId().toString()).contains("\"openInvoices\":1");

        Response applied = api().send("POST", "/api/v1/payments/credit/tenants/" + tenant.tenantId() + "/apply",
            accountant.token(), null);
        assertThat(applied.status()).isEqualTo(200);
        assertThat(applied.body()).contains("\"applied\":3000").contains("\"balance\":0");
        assertThat(paidOn(tenant.invoiceId())).isEqualByComparingTo("3000");

        Response after = api().send("GET", "/api/v1/payments/credit", accountant.token(), null);
        assertThat(after.body()).doesNotContain(tenant.tenantId().toString());

        Response history = api().send("GET", "/api/v1/payments/credit/tenants/" + tenant.tenantId(), accountant.token(), null);
        assertThat(history.status()).isEqualTo(200);
        assertThat(history.body()).contains("\"kind\":\"ADJUSTMENT\"").contains("\"kind\":\"APPLIED\"");
        assertThat(api().send("GET", "/api/v1/payments/credit/tenants/" + UUID.randomUUID(), accountant.token(), null).body())
            .contains("Tenant not found");
    }

    // ------------------------------------------------------------------ helpers

    private void addCredit(UUID tenantId, String amount) {
        jdbc().sql("INSERT INTO tenant_credit_entries (tenant_id, amount, kind, note) VALUES (:t, CAST(:a AS numeric), 'ADJUSTMENT', 'test')")
            .param("t", tenantId)
            .param("a", amount)
            .update();
    }

    /** Pays the tenant's code more than the invoice owes, so that the rest waits in the Paybill queue. */
    private String overpay(TenantFixture tenant, String amount) {
        String trans = newTransId();
        String code = jdbc().sql("SELECT payment_code FROM leases WHERE id = :id").param("id", tenant.leaseId())
            .query(String.class).single();
        confirm(trans, amount, code, "254700000010");
        assertThat(c2bStatus(trans)).isEqualTo("PARTIAL");
        return trans;
    }

    private Response confirm(String transId, String amount, String billRef, String msisdn) {
        String body = "{\"TransactionType\":\"Pay Bill\",\"TransID\":\"" + transId + "\",\"TransTime\":\"20261209101500\","
            + "\"TransAmount\":\"" + amount + "\",\"BusinessShortCode\":\"600638\",\"BillRefNumber\":\"" + billRef
            + "\",\"MSISDN\":\"" + msisdn + "\",\"FirstName\":\"Test\",\"LastName\":\"Payer\"}";
        return api().send("POST", "/api/v1/c2b/" + SECRET + "/confirmation", null, body);
    }

    private static String newTransId() {
        return "CR" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
    }

    private UUID c2bId(String trans) {
        return jdbc().sql("SELECT id FROM c2b_transactions WHERE trans_id = :t").param("t", trans)
            .query((rs, n) -> rs.getObject(1, UUID.class)).single();
    }

    private String c2bStatus(String trans) {
        return jdbc().sql("SELECT status FROM c2b_transactions WHERE trans_id = :t").param("t", trans)
            .query(String.class).single();
    }

    private BigDecimal balanceOf(UUID tenantId) {
        return jdbc().sql("SELECT COALESCE(SUM(amount), 0) FROM tenant_credit_entries WHERE tenant_id = :t")
            .param("t", tenantId).query(BigDecimal.class).single();
    }

    private long entries(UUID tenantId, String kind) {
        return jdbc().sql("SELECT count(*) FROM tenant_credit_entries WHERE tenant_id = :t AND kind = :k")
            .param("t", tenantId).param("k", kind).query(Long.class).single();
    }

    private long methodPayments(UUID invoiceId, String method) {
        return jdbc().sql("SELECT count(*) FROM payments WHERE invoice_id = :i AND method = :m AND status = 'SUCCESS'")
            .param("i", invoiceId).param("m", method).query(Long.class).single();
    }

    private long auditCount(UUID tenantId, String action) {
        return jdbc().sql("SELECT count(*) FROM audit_log WHERE entity_id = :id AND action = :a")
            .param("id", tenantId.toString()).param("a", action).query(Long.class).single();
    }

    private Invoice invoice(UUID id) {
        return invoiceRepository.findById(id).orElseThrow();
    }

    private BigDecimal paidOn(UUID invoiceId) {
        return invoice(invoiceId).getAmountPaid();
    }
}
