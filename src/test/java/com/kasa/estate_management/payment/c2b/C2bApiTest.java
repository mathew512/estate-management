package com.kasa.estate_management.payment.c2b;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.billing.model.Invoice;
import com.kasa.estate_management.billing.repository.InvoiceRepository;
import com.kasa.estate_management.property.model.Property;
import com.kasa.estate_management.property.model.Unit;
import com.kasa.estate_management.support.ApiTestSupport;
import com.kasa.estate_management.support.TestApi.Response;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class C2bApiTest extends ApiTestSupport {

    private static final String SECRET = "test-callback-secret";

    @Autowired private C2bService c2bService;
    @Autowired private InvoiceRepository invoiceRepository;

    // ------------------------------------------------------------------ codes

    @Test
    void everyLeaseGetsAValidUniquePaymentCodeWithoutAnyoneAskingForIt() {
        TenantFixture a = tenantWithInvoice("10000");
        TenantFixture b = tenantWithInvoice("10000");

        String codeA = codeOf(a.leaseId());
        String codeB = codeOf(b.leaseId());

        assertThat(PaymentCodes.isValid(codeA)).as(codeA).isTrue();
        assertThat(PaymentCodes.isValid(codeB)).as(codeB).isTrue();
        assertThat(codeA).isNotEqualTo(codeB);
        assertThat(jdbc().sql("SELECT count(*) FROM leases WHERE payment_code IS NULL").query(Long.class).single()).isZero();
    }

    @Test
    void aTenantSeesTheirOwnPaymentCodeAndTheBusinessNumber() {
        TenantFixture tenant = tenantWithInvoice("10000");

        Response info = api().send("GET", "/api/v1/me/payment-info", tenant.token(), null);

        assertThat(info.status()).isEqualTo(200);
        assertThat(info.body()).contains("\"paybillNumber\":\"555000\"").contains(codeOf(tenant.leaseId()));
        assertThat(api().send("GET", "/api/v1/me/payment-info", staff(Role.ADMIN).token(), null).status()).isEqualTo(403);
        assertThat(api().send("GET", "/api/v1/me/payment-info", null, null).status()).isEqualTo(403);
    }

    // ------------------------------------------------------------------ paybill

    @Test
    void aPaymentWithTheRightCodePaysTheOldestInvoiceFirstAndSpillsIntoTheNext() {
        TenantFixture tenant = tenantWithInvoice("10000");
        invoiceService.generateInvoice(tenant.leaseId(), LocalDate.of(2026, 12, 1), null);
        String trans = newTransId();

        Response response = confirm(SECRET, trans, "14000", codeOf(tenant.leaseId()), "254700000001");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body()).contains("\"ResultCode\":\"0\"");
        assertThat(statusOf(trans)).isEqualTo("APPLIED");
        assertThat(appliedOf(trans)).isEqualByComparingTo("14000");

        assertThat(paidOn(tenant.invoiceId())).isEqualByComparingTo("10000");
        List<BigDecimal> december = jdbc().sql("SELECT amount_paid FROM invoices WHERE lease_id = :l AND period_month = '2026-12-01'")
            .param("l", tenant.leaseId()).query(BigDecimal.class).list();
        assertThat(december.get(0)).isEqualByComparingTo("4000");

        assertThat(jdbc().sql("SELECT count(*) FROM payments WHERE reference = :r AND status = 'SUCCESS'")
            .param("r", "C2B " + trans).query(Long.class).single()).isEqualTo(2);
        // personal details are not kept once a payment has been applied
        assertThat(jdbc().sql("SELECT payer_name FROM c2b_transactions WHERE trans_id = :t")
            .param("t", trans).query(String.class).optional().orElse(null)).isNull();
    }

    @Test
    void theCodeTypedWithSpacesAndHyphensStillMatches() {
        TenantFixture tenant = tenantWithInvoice("10000");
        String code = codeOf(tenant.leaseId());
        String sloppy = code.substring(0, 3) + " - " + code.substring(3);
        String trans = newTransId();

        confirm(SECRET, trans, "2500", sloppy, "254700000002");

        assertThat(statusOf(trans)).isEqualTo("APPLIED");
        assertThat(paidOn(tenant.invoiceId())).isEqualByComparingTo("2500");
    }

    @Test
    void theSameTransactionDeliveredTwiceChangesNothingTheSecondTime() {
        TenantFixture tenant = tenantWithInvoice("10000");
        String trans = newTransId();

        assertThat(confirm(SECRET, trans, "3000", codeOf(tenant.leaseId()), "254700000003").status()).isEqualTo(200);
        assertThat(confirm(SECRET, trans, "3000", codeOf(tenant.leaseId()), "254700000003").status()).isEqualTo(200);

        assertThat(paidOn(tenant.invoiceId())).isEqualByComparingTo("3000");
        assertThat(jdbc().sql("SELECT count(*) FROM c2b_transactions WHERE trans_id = :t").param("t", trans)
            .query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc().sql("SELECT count(*) FROM payments WHERE reference = :r").param("r", "C2B " + trans)
            .query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void anOverpaymentAppliesWhatIsOwedAndHoldsTheRestForStaff() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture tenant = tenantWithInvoice("10000");
        String trans = newTransId();

        confirm(SECRET, trans, "15000", codeOf(tenant.leaseId()), "254700000004");

        assertThat(statusOf(trans)).isEqualTo("PARTIAL");
        assertThat(appliedOf(trans)).isEqualByComparingTo("10000");
        assertThat(paidOn(tenant.invoiceId())).isEqualByComparingTo("10000");

        Response waiting = api().send("GET", "/api/v1/payments/c2b?attention=true&q=" + trans, accountant.token(), null);
        assertThat(waiting.body())
            .contains(trans)
            .contains("\"unappliedAmount\":5000")
            .contains("\"status\":\"PARTIAL\"")
            .contains("\"tenantName\":\"Test Tenant\"");
        assertThat(count(accountant)).isGreaterThanOrEqualTo(1);
    }

    @Test
    void aWrongSecretIsNotFoundAndStoresNothing() {
        TenantFixture tenant = tenantWithInvoice("10000");
        String trans = newTransId();

        assertThat(confirm("wrong-secret", trans, "3000", codeOf(tenant.leaseId()), "254700000005").status()).isEqualTo(404);
        assertThat(api().send("POST", "/api/v1/c2b/wrong-secret/validation", null, "{}").status()).isEqualTo(404);

        assertThat(jdbc().sql("SELECT count(*) FROM c2b_transactions WHERE trans_id = :t").param("t", trans)
            .query(Long.class).single()).isZero();
        assertThat(paidOn(tenant.invoiceId())).isEqualByComparingTo("0");
    }

    @Test
    void anUnusableMessageIsRefusedAndNothingIsStored() {
        assertThat(api().send("POST", "/api/v1/c2b/" + SECRET + "/confirmation", null,
            "{\"TransAmount\":\"100\"}").status()).isEqualTo(400);
        assertThat(api().send("POST", "/api/v1/c2b/" + SECRET + "/confirmation", null,
            "{\"TransID\":\"" + newTransId() + "\",\"TransAmount\":\"abc\"}").status()).isEqualTo(400);
        assertThat(api().send("POST", "/api/v1/c2b/" + SECRET + "/confirmation", null,
            "{\"TransID\":\"" + newTransId() + "\",\"TransAmount\":\"-5\"}").status()).isEqualTo(400);
    }

    @Test
    void aMistypedOrUnknownCodeMovesNoMoneyAndWaitsForStaff() {
        TenantFixture tenant = tenantWithInvoice("10000");
        String typo = codeOf(tenant.leaseId());
        typo = typo.substring(0, typo.length() - 1) + ((typo.charAt(typo.length() - 1) - '0' + 1) % 10);
        String mistyped = newTransId();
        String unknown = newTransId();

        confirm(SECRET, mistyped, "3000", typo, "254700000006");
        confirm(SECRET, unknown, "3000", "000000", "254700000006"); // a valid code that no tenancy has

        assertThat(statusOf(mistyped)).isEqualTo("UNMATCHED");
        assertThat(statusOf(unknown)).isEqualTo("UNMATCHED");
        assertThat(noteOf(mistyped)).contains("typing mistake");
        assertThat(noteOf(unknown)).contains("No tenancy has this payment code");
        assertThat(paidOn(tenant.invoiceId())).isEqualByComparingTo("0");
        assertThat(jdbc().sql("SELECT payer_name FROM c2b_transactions WHERE trans_id = :t")
            .param("t", mistyped).query(String.class).single()).isEqualTo("Test Payer");
    }

    // ------------------------------------------------------------------ till

    @Test
    void aTillPaymentWithNoAccountNumberIsMatchedByThePhoneWhenThatIsUnambiguous() {
        TenantFixture tenant = tenantWithInvoice("10000");
        String plain = msisdnOf(tenant.tenantId());
        String viaPlain = newTransId();
        String viaHash = newTransId();

        confirm(SECRET, viaPlain, "1000", "", plain);
        confirm(SECRET, viaHash, "2000", "", sha256(plain).toUpperCase());

        assertThat(statusOf(viaPlain)).isEqualTo("APPLIED");
        assertThat(statusOf(viaHash)).isEqualTo("APPLIED");
        assertThat(paidOn(tenant.invoiceId())).isEqualByComparingTo("3000");
    }

    @Test
    void aTillPaymentIsNeverGuessedWhenThePhoneIsHiddenAmbiguousOrUnknown() {
        TenantFixture tenant = tenantWithInvoice("10000");
        String plain = msisdnOf(tenant.tenantId());
        // the same tenant takes a second active lease, so the phone no longer says which one is meant
        Property property = propertyService.createProperty("Second Plaza " + shortId(), "Nairobi");
        Unit unit = unitService.addUnit(property.getId(), "S1", new BigDecimal("9000"), null);
        leaseService.createLease(unit.getId(), tenant.tenantId(), NOV, new BigDecimal("9000"), BigDecimal.ZERO);

        String ambiguous = newTransId();
        String hidden = newTransId();
        String stranger = newTransId();
        confirm(SECRET, ambiguous, "1000", "", plain);
        confirm(SECRET, hidden, "1000", "", "2547 ***** 126");
        confirm(SECRET, stranger, "1000", "", "254799999999");

        assertThat(statusOf(ambiguous)).isEqualTo("UNMATCHED");
        assertThat(noteOf(ambiguous)).contains("more than one active lease");
        assertThat(statusOf(hidden)).isEqualTo("UNMATCHED");
        assertThat(statusOf(stranger)).isEqualTo("UNMATCHED");
        assertThat(paidOn(tenant.invoiceId())).isEqualByComparingTo("0");
    }

    @Test
    void aWrongAccountNumberIsNotRescuedByThePhoneNumber() {
        TenantFixture tenant = tenantWithInvoice("10000");
        String trans = newTransId();

        confirm(SECRET, trans, "1000", "000000", msisdnOf(tenant.tenantId()));

        assertThat(statusOf(trans)).isEqualTo("UNMATCHED");
        assertThat(paidOn(tenant.invoiceId())).isEqualByComparingTo("0");
    }

    // ------------------------------------------------------------------ staff

    @Test
    void staffCanApplyAWaitingPaymentToAnInvoiceInFullButNeverMoreThanItOwes() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture tenant = tenantWithInvoice("10000");
        String trans = newTransId();
        confirm(SECRET, trans, "12000", "000000", "254700000007");
        UUID id = idOf(trans);
        String path = "/api/v1/payments/c2b/" + id + "/assign";

        Response tooBig = api().send("POST", path, accountant.token(), "{\"invoiceId\":\"" + tenant.invoiceId() + "\"}");
        assertThat(tooBig.status()).isEqualTo(400);
        assertThat(tooBig.body()).contains("exceeds the outstanding balance");
        assertThat(statusOf(trans)).isEqualTo("UNMATCHED");
        assertThat(paidOn(tenant.invoiceId())).isEqualByComparingTo("0");

        String small = newTransId();
        confirm(SECRET, small, "4000", "000000", "254700000007");
        Response done = api().send("POST", "/api/v1/payments/c2b/" + idOf(small) + "/assign", accountant.token(),
            "{\"invoiceId\":\"" + tenant.invoiceId() + "\",\"note\":\"Confirmed with the payer by phone\"}");

        assertThat(done.status()).isEqualTo(200);
        assertThat(done.body()).contains("\"status\":\"RESOLVED\"").contains("Confirmed with the payer by phone");
        assertThat(paidOn(tenant.invoiceId())).isEqualByComparingTo("4000");
        assertThat(jdbc().sql("SELECT payer_name FROM c2b_transactions WHERE trans_id = :t").param("t", small)
            .query(String.class).optional().orElse(null)).isNull();

        Response again = api().send("POST", "/api/v1/payments/c2b/" + idOf(small) + "/assign", accountant.token(),
            "{\"invoiceId\":\"" + tenant.invoiceId() + "\"}");
        assertThat(again.status()).isEqualTo(400);
        assertThat(again.body()).contains("already been dealt with");
        assertThat(paidOn(tenant.invoiceId())).isEqualByComparingTo("4000");
    }

    @Test
    void theRemainderOfAnOverpaymentCanOnlyGoToTheSameTenant() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture tenant = tenantWithInvoice("10000");
        TenantFixture stranger = tenantWithInvoice("10000");
        String trans = newTransId();
        confirm(SECRET, trans, "13000", codeOf(tenant.leaseId()), "254700000008"); // 10000 applied, 3000 waiting

        Response refused = api().send("POST", "/api/v1/payments/c2b/" + idOf(trans) + "/assign", accountant.token(),
            "{\"invoiceId\":\"" + stranger.invoiceId() + "\"}");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("same tenant");
        assertThat(paidOn(stranger.invoiceId())).isEqualByComparingTo("0");
        assertThat(statusOf(trans)).isEqualTo("PARTIAL");
    }

    @Test
    void handlingAWaitingPaymentOutsideTheSystemNeedsANoteAndTouchesNoInvoice() {
        Staff admin = staff(Role.ADMIN);
        TenantFixture tenant = tenantWithInvoice("10000");
        String trans = newTransId();
        confirm(SECRET, trans, "5000", "000000", "254700000009");
        String path = "/api/v1/payments/c2b/" + idOf(trans) + "/resolve";

        assertThat(api().send("POST", path, admin.token(), "{\"note\":\"\"}").status()).isEqualTo(400);
        assertThat(api().send("POST", path, admin.token(), "{}").status()).isEqualTo(400);
        assertThat(statusOf(trans)).isEqualTo("UNMATCHED");

        Response done = api().send("POST", path, admin.token(), "{\"note\":\"Refunded to the payer\"}");
        assertThat(done.status()).isEqualTo(200);
        assertThat(done.body()).contains("\"status\":\"RESOLVED\"");
        assertThat(paidOn(tenant.invoiceId())).isEqualByComparingTo("0");
        assertThat(api().send("POST", path, admin.token(), "{\"note\":\"again\"}").status()).isEqualTo(400);
    }

    @Test
    void onlyFinanceStaffSeeThePaybillListAndOnlyAdministratorsRegisterOrSimulate() {
        Staff accountant = staff(Role.ACCOUNTANT);
        Staff admin = staff(Role.ADMIN);
        TenantFixture tenant = tenantWithInvoice("1000");

        for (String token : new String[] {null, staff(Role.PROPERTY_MANAGER).token(), staff(Role.CARETAKER).token(), tenant.token()}) {
            assertThat(api().send("GET", "/api/v1/payments/c2b", token, null).status()).isEqualTo(403);
            assertThat(api().send("GET", "/api/v1/payments/c2b/attention-count", token, null).status()).isEqualTo(403);
            assertThat(api().send("GET", "/api/v1/payments/c2b/setup", token, null).status()).isEqualTo(403);
            assertThat(api().send("POST", "/api/v1/payments/c2b/register-urls", token, null).status()).isEqualTo(403);
        }

        assertThat(api().send("GET", "/api/v1/payments/c2b", accountant.token(), null).status()).isEqualTo(200);
        assertThat(api().send("GET", "/api/v1/payments/c2b", admin.token(), null).status()).isEqualTo(200);
        assertThat(api().send("POST", "/api/v1/payments/c2b/register-urls", accountant.token(), null).status()).isEqualTo(403);
        assertThat(api().send("POST", "/api/v1/payments/c2b/simulate", accountant.token(),
            "{\"kind\":\"PAYBILL\",\"amount\":10}").status()).isEqualTo(403);

        // an administrator is allowed, but the test settings leave Paybill unconfigured
        Response notReady = api().send("POST", "/api/v1/payments/c2b/register-urls", admin.token(), null);
        assertThat(notReady.status()).isEqualTo(503);
        assertThat(notReady.body()).contains("not set up");
    }

    // ------------------------------------------------------------------ validation address and retries

    @Test
    void theValidationAddressRefusesAMistypedAccountNumberAndAcceptsTheRest() {
        TenantFixture tenant = tenantWithInvoice("10000");
        String path = "/api/v1/c2b/" + SECRET + "/validation";
        String code = codeOf(tenant.leaseId());

        assertThat(api().send("POST", path, null, "{\"BillRefNumber\":\"" + code + "\"}").body())
            .contains("\"ResultCode\":\"0\"");
        assertThat(api().send("POST", path, null, "{\"BillRefNumber\":\"\"}").body())
            .contains("\"ResultCode\":\"0\"");
        assertThat(api().send("POST", path, null, "{}").body()).contains("\"ResultCode\":\"0\"");
        assertThat(api().send("POST", path, null, "{\"BillRefNumber\":\"123456\"}").body())
            .contains("C2B00012");
        assertThat(api().send("POST", path, null, "{\"BillRefNumber\":\"000000\"}").body())
            .contains("C2B00012");
    }

    @Test
    void aConfirmationThatWasStoredButNeverProcessedIsPickedUpByTheRetry() {
        TenantFixture tenant = tenantWithInvoice("10000");
        String trans = newTransId();
        jdbc().sql("INSERT INTO c2b_transactions (trans_id, amount, bill_ref, status, received_at)"
                + " VALUES (:t, 1500, :ref, 'RECEIVED', now() - interval '5 minutes')")
            .param("t", trans)
            .param("ref", codeOf(tenant.leaseId()))
            .update();

        c2bService.retryReceived();

        assertThat(statusOf(trans)).isEqualTo("APPLIED");
        assertThat(paidOn(tenant.invoiceId())).isEqualByComparingTo("1500");
    }

    // ------------------------------------------------------------------ helpers

    private Response confirm(String secret, String transId, String amount, String billRef, String msisdn) {
        String body = "{\"TransactionType\":\"Pay Bill\",\"TransID\":\"" + transId + "\",\"TransTime\":\"20261209101500\","
            + "\"TransAmount\":\"" + amount + "\",\"BusinessShortCode\":\"600638\",\"BillRefNumber\":\""
            + (billRef == null ? "" : billRef) + "\",\"MSISDN\":\"" + msisdn + "\",\"FirstName\":\"Test\","
            + "\"LastName\":\"Payer\"}";
        return api().send("POST", "/api/v1/c2b/" + secret + "/confirmation", null, body);
    }

    private static String newTransId() {
        return "TX" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
    }

    private String codeOf(UUID leaseId) {
        return jdbc().sql("SELECT payment_code FROM leases WHERE id = :id").param("id", leaseId).query(String.class).single();
    }

    private String msisdnOf(UUID tenantId) {
        String phone = jdbc().sql("SELECT phone_number FROM tenants WHERE id = :id").param("id", tenantId)
            .query(String.class).single();
        return "254" + phone.substring(1);
    }

    private String statusOf(String trans) {
        return jdbc().sql("SELECT status FROM c2b_transactions WHERE trans_id = :t").param("t", trans)
            .query(String.class).single();
    }

    private String noteOf(String trans) {
        return jdbc().sql("SELECT note FROM c2b_transactions WHERE trans_id = :t").param("t", trans)
            .query(String.class).single();
    }

    private BigDecimal appliedOf(String trans) {
        return jdbc().sql("SELECT applied_amount FROM c2b_transactions WHERE trans_id = :t").param("t", trans)
            .query(BigDecimal.class).single();
    }

    private UUID idOf(String trans) {
        return jdbc().sql("SELECT id FROM c2b_transactions WHERE trans_id = :t").param("t", trans)
            .query((rs, n) -> rs.getObject(1, UUID.class)).single();
    }

    private BigDecimal paidOn(UUID invoiceId) {
        Invoice invoice = invoiceRepository.findById(invoiceId).orElseThrow();
        return invoice.getAmountPaid();
    }

    private long count(Staff staff) {
        String body = api().send("GET", "/api/v1/payments/c2b/attention-count", staff.token(), null).body();
        return Long.parseLong(body.replaceAll("[^0-9]", ""));
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
