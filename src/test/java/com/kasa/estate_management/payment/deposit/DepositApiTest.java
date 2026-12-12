package com.kasa.estate_management.payment.deposit;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.billing.model.Invoice;
import com.kasa.estate_management.billing.model.InvoiceStatus;
import com.kasa.estate_management.billing.repository.InvoiceRepository;
import com.kasa.estate_management.support.ApiTestSupport;
import com.kasa.estate_management.support.TestApi.Paged;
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

class DepositApiTest extends ApiTestSupport {

    @Autowired private InvoiceRepository invoiceRepository;

    @Test
    void theDepositIsRecordedInPartsNeverBeyondWhatTheLeaseAsksFor() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture t = leaseWithDeposit("10000", "20000");
        String path = "/api/v1/payments/deposits/" + t.leaseId() + "/receive";

        assertThat(post(path, accountant, "{\"amount\":8000}").status()).isEqualTo(400);
        assertThat(post(path, accountant, "{\"amount\":0,\"note\":\"x\"}").status()).isEqualTo(400);
        assertThat(post(path, accountant, "{\"amount\":8000,\"note\":\"\"}").status()).isEqualTo(400);

        Response first = post(path, accountant, "{\"amount\":8000,\"note\":\"Cash, receipt book 14\"}");
        assertThat(first.status()).isEqualTo(200);
        assertThat(first.body()).contains("\"received\":8000").contains("\"held\":8000").contains("\"expected\":20000");

        Response tooMuch = post(path, accountant, "{\"amount\":13000,\"note\":\"x\"}");
        assertThat(tooMuch.status()).isEqualTo(400);
        assertThat(tooMuch.body()).contains("at most 12000");

        assertThat(post(path, accountant, "{\"amount\":12000,\"note\":\"M-Pesa QXY12\"}").body()).contains("\"held\":20000");
        Response full = post(path, accountant, "{\"amount\":1,\"note\":\"x\"}");
        assertThat(full.status()).isEqualTo(400);
        assertThat(full.body()).contains("at most 0");

        assertThat(held(t.leaseId())).isEqualByComparingTo("20000");
        assertThat(auditCount(t.leaseId(), "DEPOSIT_RECEIVED")).isEqualTo(2);
    }

    @Test
    void usingOrRefundingTheDepositIsRefusedWhileTheLeaseIsStillActive() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture t = leaseWithDeposit("10000", "20000");
        hold(t.leaseId(), "20000");
        String base = "/api/v1/payments/deposits/" + t.leaseId();

        for (Response r : new Response[] {
            post(base + "/deduct", accountant, "{\"amount\":100,\"category\":\"DAMAGE\",\"note\":\"x\"}"),
            post(base + "/apply", accountant, "{}"),
            post(base + "/refund", accountant, "{\"amount\":100,\"note\":\"x\"}")}) {
            assertThat(r.status()).isEqualTo(400);
            assertThat(r.body()).contains("still active");
        }
        assertThat(held(t.leaseId())).isEqualByComparingTo("20000");
    }

    @Test
    void deductionsNeedARealReasonANoteAndNeverMoreThanIsHeld() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture t = leaseWithDeposit("10000", "20000");
        endLease(t.leaseId());
        hold(t.leaseId(), "20000");
        String path = "/api/v1/payments/deposits/" + t.leaseId() + "/deduct";

        assertThat(post(path, accountant, "{\"amount\":500,\"category\":\"FOOD\",\"note\":\"x\"}").body()).contains("Choose a reason");
        assertThat(post(path, accountant, "{\"amount\":500,\"category\":\"DAMAGE\"}").status()).isEqualTo(400);
        Response tooMuch = post(path, accountant, "{\"amount\":25000,\"category\":\"DAMAGE\",\"note\":\"x\"}");
        assertThat(tooMuch.status()).isEqualTo(400);
        assertThat(tooMuch.body()).contains("exceeds the deposit held");
        assertThat(held(t.leaseId())).isEqualByComparingTo("20000");

        Response done = post(path, accountant, "{\"amount\":5000,\"category\":\"damage\",\"note\":\"Broken window\"}");
        assertThat(done.status()).isEqualTo(200);
        assertThat(done.body()).contains("\"held\":15000");
        assertThat(entries(t.leaseId(), "DEDUCTION")).isEqualTo(1);
        assertThat(auditCount(t.leaseId(), "DEPOSIT_DEDUCTED")).isEqualTo(1);
    }

    @Test
    void theDepositPaysUnpaidRentOldestFirstAndShowsAsADepositPayment() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture t = leaseWithDeposit("10000", "20000");
        UUID december = invoiceService.generateInvoice(t.leaseId(), LocalDate.of(2026, 12, 1), null).getId();
        endLease(t.leaseId());
        hold(t.leaseId(), "15000");
        String path = "/api/v1/payments/deposits/" + t.leaseId() + "/apply";

        Response done = post(path, accountant, "{}");

        assertThat(done.status()).isEqualTo(200);
        assertThat(done.body()).contains("\"applied\":15000").contains("\"held\":0");
        assertThat(paid(t.invoiceId())).isEqualByComparingTo("10000");
        assertThat(invoice(t.invoiceId()).getStatus()).isEqualTo(InvoiceStatus.PAID);
        assertThat(paid(december)).isEqualByComparingTo("5000");
        assertThat(methodPayments(t.invoiceId())).isEqualTo(1);
        assertThat(methodPayments(december)).isEqualTo(1);
        assertThat(entries(t.leaseId(), "APPLIED")).isEqualTo(2);
        assertThat(auditCount(t.leaseId(), "DEPOSIT_APPLIED")).isEqualTo(1);

        Response statement = api().send("GET", "/api/v1/tenants/" + t.tenantId() + "/statement", accountant.token(), null);
        assertThat(statement.body()).contains("Payment received (Deposit)");

        Response again = post(path, accountant, "{}");
        assertThat(again.status()).isEqualTo(400);
        assertThat(again.body()).contains("no deposit held");
    }

    @Test
    void theDepositOnlyPaysWhatIsOwedAndAnExplicitAmountCannotExceedWhatIsHeld() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture t = leaseWithDeposit("10000", "30000");
        endLease(t.leaseId());
        hold(t.leaseId(), "30000");
        String path = "/api/v1/payments/deposits/" + t.leaseId() + "/apply";

        Response tooMuch = post(path, accountant, "{\"amount\":40000}");
        assertThat(tooMuch.status()).isEqualTo(400);
        assertThat(tooMuch.body()).contains("exceeds the deposit held");

        Response done = post(path, accountant, "{}");
        assertThat(done.body()).contains("\"applied\":10000").contains("\"held\":20000");

        Response nothingOwed = post(path, accountant, "{}");
        assertThat(nothingOwed.status()).isEqualTo(400);
        assertThat(nothingOwed.body()).contains("no unpaid invoices");
        assertThat(held(t.leaseId())).isEqualByComparingTo("20000");
    }

    @Test
    void aRefundNeedsANoteAndNeverMoreThanIsHeldAndTheLedgerBalancesToZero() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture t = leaseWithDeposit("10000", "20000");
        endLease(t.leaseId());
        hold(t.leaseId(), "20000");
        String path = "/api/v1/payments/deposits/" + t.leaseId() + "/refund";

        assertThat(post(path, accountant, "{\"amount\":100}").status()).isEqualTo(400);
        Response tooMuch = post(path, accountant, "{\"amount\":25000,\"note\":\"x\"}");
        assertThat(tooMuch.status()).isEqualTo(400);
        assertThat(tooMuch.body()).contains("exceeds the deposit held");

        assertThat(post("/api/v1/payments/deposits/" + t.leaseId() + "/deduct", accountant,
            "{\"amount\":4000,\"category\":\"CLEANING\",\"note\":\"Deep clean\"}").status()).isEqualTo(200);
        Response done = post(path, accountant, "{\"amount\":16000,\"note\":\"Sent by M-Pesa, ref QXY12\"}");

        assertThat(done.status()).isEqualTo(200);
        assertThat(done.body()).contains("\"held\":0");
        assertThat(held(t.leaseId())).isEqualByComparingTo("0");
        assertThat(auditCount(t.leaseId(), "DEPOSIT_REFUNDED")).isEqualTo(1);
        assertThat(post(path, accountant, "{\"amount\":1,\"note\":\"x\"}").body()).contains("exceeds the deposit held");
    }

    @Test
    void twoRefundsAtTheSameMomentCannotTakeMoreThanIsHeld() throws Exception {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture t = leaseWithDeposit("10000", "20000");
        endLease(t.leaseId());
        hold(t.leaseId(), "20000");
        String path = "/api/v1/payments/deposits/" + t.leaseId() + "/refund";

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            results.add(pool.submit(() -> {
                start.await();
                return post(path, accountant, "{\"amount\":12000,\"note\":\"race\"}").status();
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
        assertThat(held(t.leaseId())).isEqualByComparingTo("8000");
    }

    @Test
    void onlyFinanceStaffManageDepositsAndATenantSeesOnlyTheirOwnStatementWithoutStaffNames() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture mine = leaseWithDeposit("10000", "20000");
        TenantFixture other = leaseWithDeposit("10000", "20000");
        post("/api/v1/payments/deposits/" + mine.leaseId() + "/receive", accountant, "{\"amount\":5000,\"note\":\"Cash\"}");
        String one = "/api/v1/payments/deposits/" + mine.leaseId();

        for (String token : new String[] {null, staff(Role.PROPERTY_MANAGER).token(), staff(Role.CARETAKER).token(), mine.token()}) {
            assertThat(api().send("GET", "/api/v1/payments/deposits", token, null).status()).isEqualTo(403);
            assertThat(api().send("GET", "/api/v1/payments/deposits/attention-count", token, null).status()).isEqualTo(403);
            assertThat(api().send("GET", one, token, null).status()).isEqualTo(403);
            assertThat(api().send("POST", one + "/receive", token, "{\"amount\":1,\"note\":\"x\"}").status()).isEqualTo(403);
            assertThat(api().send("POST", one + "/refund", token, "{\"amount\":1,\"note\":\"x\"}").status()).isEqualTo(403);
        }

        Response staffView = api().send("GET", one, accountant.token(), null);
        assertThat(staffView.status()).isEqualTo(200);
        assertThat(staffView.body()).contains("\"createdBy\":\"Test ACCOUNTANT\"").contains("\"held\":5000");

        Response list = api().send("GET", "/api/v1/me/deposits", mine.token(), null);
        assertThat(list.status()).isEqualTo(200);
        assertThat(list.body()).contains(mine.leaseId().toString()).doesNotContain(other.leaseId().toString());

        Response own = api().send("GET", "/api/v1/me/deposits/" + mine.leaseId(), mine.token(), null);
        assertThat(own.status()).isEqualTo(200);
        assertThat(own.body()).contains("\"held\":5000").contains("\"createdBy\":null").doesNotContain("Test ACCOUNTANT");

        Response someoneElses = api().send("GET", "/api/v1/me/deposits/" + other.leaseId(), mine.token(), null);
        Response missing = api().send("GET", "/api/v1/me/deposits/" + UUID.randomUUID(), mine.token(), null);
        assertThat(someoneElses.status()).isEqualTo(400);
        assertThat(someoneElses.body()).contains("Lease not found");
        assertThat(missing.status()).isEqualTo(400);
        assertThat(missing.body()).contains("Lease not found");
        assertThat(api().send("GET", "/api/v1/me/deposits", accountant.token(), null).status()).isEqualTo(403);
        assertThat(api().send("GET", "/api/v1/me/deposits", null, null).status()).isEqualTo(403);
    }

    @Test
    void theListFindsDepositsToSettleAndDepositsNotFullyReceivedAndPages() {
        Staff accountant = staff(Role.ACCOUNTANT);
        String tag = shortId();
        TenantFixture ended = leaseWithDeposit("10000", "20000");
        TenantFixture partial = leaseWithDeposit("10000", "20000");
        TenantFixture complete = leaseWithDeposit("10000", "20000");
        rename(ended, "Dep Ended " + tag);
        rename(partial, "Dep Partial " + tag);
        rename(complete, "Dep Complete " + tag);
        endLease(ended.leaseId());
        hold(ended.leaseId(), "20000");
        hold(partial.leaseId(), "5000");
        hold(complete.leaseId(), "20000");
        String q = "&q=Dep%20";

        String toSettle = api().send("GET", "/api/v1/payments/deposits?view=TO_REFUND&limit=300" + q + tag.substring(0, 0), accountant.token(), null).body();
        assertThat(toSettle).contains(ended.leaseId().toString())
            .doesNotContain(partial.leaseId().toString()).doesNotContain(complete.leaseId().toString());

        String missing = api().send("GET", "/api/v1/payments/deposits?view=MISSING&limit=300", accountant.token(), null).body();
        assertThat(missing).contains(partial.leaseId().toString())
            .doesNotContain(ended.leaseId().toString()).doesNotContain(complete.leaseId().toString());

        String all = api().send("GET", "/api/v1/payments/deposits?view=ALL&q=" + tag + "&limit=300", accountant.token(), null).body();
        assertThat(all).contains(ended.leaseId().toString(), partial.leaseId().toString(), complete.leaseId().toString());

        Paged page = api().getPaged("/api/v1/payments/deposits?view=ALL&q=" + tag + "&limit=1", accountant.token());
        assertThat(page.status()).isEqualTo(200);
        assertThat(page.total()).isEqualTo(3);
        assertThat(page.body().split("\"leaseId\"", -1).length - 1).isEqualTo(1);

        String count = api().send("GET", "/api/v1/payments/deposits/attention-count", accountant.token(), null).body();
        assertThat(Long.parseLong(count.replaceAll("[^0-9]", ""))).isGreaterThanOrEqualTo(1);
        assertThat(api().send("GET", "/api/v1/payments/deposits?view=BANANA", accountant.token(), null).status()).isEqualTo(400);
    }

    @Test
    void theStatementListsEveryMovementNewestFirstWithTheCompanyAndWhatIsStillOwed() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture t = leaseWithDeposit("10000", "20000");
        post("/api/v1/payments/deposits/" + t.leaseId() + "/receive", accountant, "{\"amount\":20000,\"note\":\"Bank transfer\"}");
        endLease(t.leaseId());
        post("/api/v1/payments/deposits/" + t.leaseId() + "/deduct", accountant,
            "{\"amount\":3000,\"category\":\"KEYS\",\"note\":\"Lost gate key\"}");

        Response statement = api().send("GET", "/api/v1/payments/deposits/" + t.leaseId(), accountant.token(), null);

        assertThat(statement.status()).isEqualTo(200);
        String body = statement.body();
        assertThat(body)
            .contains("\"leaseStatus\":\"ENDED\"")
            .contains("\"expected\":20000").contains("\"received\":20000").contains("\"held\":17000")
            .contains("\"unpaidInvoices\":10000")
            .contains("\"companyName\":\"Kasa Estate\"")
            .contains("Lost gate key").contains("Bank transfer");
        assertThat(body.indexOf("\"kind\":\"DEDUCTION\"")).isLessThan(body.indexOf("\"kind\":\"RECEIVED\""));
        assertThat(api().send("GET", "/api/v1/payments/deposits/" + UUID.randomUUID(), accountant.token(), null).body())
            .contains("Lease not found");
    }

    // ------------------------------------------------------------------ helpers

    private Response post(String path, Staff staff, String body) {
        return api().send("POST", path, staff.token(), body);
    }

    private TenantFixture leaseWithDeposit(String rent, String deposit) {
        TenantFixture t = tenantWithInvoice(rent);
        jdbc().sql("UPDATE leases SET deposit_amount = CAST(:d AS numeric) WHERE id = :id")
            .param("d", deposit).param("id", t.leaseId()).update();
        return t;
    }

    private void endLease(UUID leaseId) {
        jdbc().sql("UPDATE leases SET status = 'ENDED', end_date = current_date WHERE id = :id")
            .param("id", leaseId).update();
    }

    private void hold(UUID leaseId, String amount) {
        jdbc().sql("INSERT INTO lease_deposit_entries (lease_id, amount, kind, note) VALUES (:l, CAST(:a AS numeric), 'RECEIVED', 'test')")
            .param("l", leaseId).param("a", amount).update();
    }

    private void rename(TenantFixture t, String name) {
        jdbc().sql("UPDATE tenants SET full_name = :n WHERE id = :id").param("n", name).param("id", t.tenantId()).update();
    }

    private BigDecimal held(UUID leaseId) {
        return jdbc().sql("SELECT COALESCE(SUM(amount), 0) FROM lease_deposit_entries WHERE lease_id = :id")
            .param("id", leaseId).query(BigDecimal.class).single();
    }

    private long entries(UUID leaseId, String kind) {
        return jdbc().sql("SELECT count(*) FROM lease_deposit_entries WHERE lease_id = :id AND kind = :k")
            .param("id", leaseId).param("k", kind).query(Long.class).single();
    }

    private long methodPayments(UUID invoiceId) {
        return jdbc().sql("SELECT count(*) FROM payments WHERE invoice_id = :i AND method = 'DEPOSIT' AND status = 'SUCCESS'")
            .param("i", invoiceId).query(Long.class).single();
    }

    private long auditCount(UUID leaseId, String action) {
        return jdbc().sql("SELECT count(*) FROM audit_log WHERE entity_id = :id AND action = :a")
            .param("id", leaseId.toString()).param("a", action).query(Long.class).single();
    }

    private Invoice invoice(UUID id) {
        return invoiceRepository.findById(id).orElseThrow();
    }

    private BigDecimal paid(UUID invoiceId) {
        return invoice(invoiceId).getAmountPaid();
    }
}
