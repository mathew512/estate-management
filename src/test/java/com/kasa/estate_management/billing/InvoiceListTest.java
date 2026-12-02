package com.kasa.estate_management.billing;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.payment.model.PaymentMethod;
import com.kasa.estate_management.payment.service.PaymentService;
import com.kasa.estate_management.support.ApiTestSupport;
import com.kasa.estate_management.support.TestApi.Response;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class InvoiceListTest extends ApiTestSupport {

    @Autowired private PaymentService paymentService;

    @Test
    void theListShowsWhoOwesWhatAndCanBeSearched() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture mine = tenantWithInvoice("10000");
        TenantFixture other = tenantWithInvoice("12000");

        Response response = api().send("GET",
            "/api/v1/invoices?q=" + propertyKey(mine.invoiceId()), accountant.token(), null);

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body())
            .contains(mine.invoiceId().toString())
            .contains("\"tenantName\":\"Test Tenant\"")
            .contains("\"unitNumber\":\"U1\"")
            .contains("\"balance\":10000")
            .doesNotContain(other.invoiceId().toString());
    }

    @Test
    void theListCanBeFilteredByStatusAndMonth() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture tenant = tenantWithInvoice("10000");
        String base = "/api/v1/invoices?q=" + propertyKey(tenant.invoiceId());
        String id = tenant.invoiceId().toString();

        assertThat(api().send("GET", base + "&status=PENDING", accountant.token(), null).body()).contains(id);
        assertThat(api().send("GET", base + "&status=PAID", accountant.token(), null).body()).doesNotContain(id);
        // Any date inside the month selects that month.
        assertThat(api().send("GET", base + "&month=2026-11-20", accountant.token(), null).body()).contains(id);
        assertThat(api().send("GET", base + "&month=2026-10-01", accountant.token(), null).body()).doesNotContain(id);

        paymentService.recordManualPayment(tenant.invoiceId(), new BigDecimal("10000"), PaymentMethod.CASH, "FULL");

        assertThat(api().send("GET", base + "&status=PAID", accountant.token(), null).body()).contains(id);
        assertThat(api().send("GET", base + "&status=PENDING", accountant.token(), null).body()).doesNotContain(id);
    }

    @Test
    void theDetailShowsTheNamesAndAnUnknownInvoiceIsRefused() {
        Staff accountant = staff(Role.ACCOUNTANT);
        TenantFixture tenant = tenantWithInvoice("10000");

        Response detail = api().send("GET", "/api/v1/invoices/" + tenant.invoiceId(), accountant.token(), null);
        assertThat(detail.status()).isEqualTo(200);
        assertThat(detail.field("tenantName")).isEqualTo("Test Tenant");
        assertThat(detail.field("unitNumber")).isEqualTo("U1");
        assertThat(detail.field("status")).isEqualTo("PENDING");

        Response missing = api().send("GET", "/api/v1/invoices/" + UUID.randomUUID(), accountant.token(), null);
        assertThat(missing.status()).isEqualTo(400);
        assertThat(missing.body()).contains("Invoice not found");

        assertThat(api().send("GET", "/api/v1/invoices?month=banana", accountant.token(), null).status()).isEqualTo(400);
        assertThat(api().send("GET", "/api/v1/invoices?status=banana", accountant.token(), null).status()).isEqualTo(400);
    }

    @Test
    void onlyManagementAndFinanceStaffCanReadAndOnlyFinanceCanChange() {
        TenantFixture tenant = tenantWithInvoice("10000");
        String id = tenant.invoiceId().toString();
        String path = "/api/v1/invoices/" + id;

        assertThat(api().send("GET", "/api/v1/invoices", null, null).status()).isEqualTo(403);
        assertThat(api().send("GET", path, null, null).status()).isEqualTo(403);

        Staff caretaker = staff(Role.CARETAKER);
        assertThat(api().send("GET", "/api/v1/invoices", caretaker.token(), null).status()).isEqualTo(403);
        assertThat(api().send("GET", path, caretaker.token(), null).status()).isEqualTo(403);
        assertThat(api().send("GET", "/api/v1/invoices", tenant.token(), null).status()).isEqualTo(403);

        for (Role allowed : new Role[] {Role.PROPERTY_MANAGER, Role.ACCOUNTANT, Role.ADMIN}) {
            assertThat(api().send("GET", path, staff(allowed).token(), null).status()).isEqualTo(200);
        }

        // A manager can read invoices but not change them or record money.
        Staff manager = staff(Role.PROPERTY_MANAGER);
        assertThat(api().send("PATCH", path + "/penalty", manager.token(), "{\"penaltyAmount\":100}").status())
            .isEqualTo(403);
        assertThat(api().send("POST", "/api/v1/payments/manual", manager.token(),
            "{\"invoiceId\":\"" + id + "\",\"amount\":100,\"method\":\"CASH\"}").status()).isEqualTo(403);
    }

    /** The unique part of the test property's name, to pick this test's invoice out of a shared database. */
    private String propertyKey(UUID invoiceId) {
        String name = jdbc().sql("""
                SELECT p.name FROM invoices i
                JOIN leases l ON l.id = i.lease_id
                JOIN units u ON u.id = l.unit_id
                JOIN properties p ON p.id = u.property_id
                WHERE i.id = :id""")
            .param("id", invoiceId)
            .query(String.class)
            .single();
        return name.substring("Test Plaza ".length());
    }
}
