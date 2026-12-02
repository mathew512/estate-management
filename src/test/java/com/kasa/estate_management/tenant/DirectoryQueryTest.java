package com.kasa.estate_management.tenant;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.property.model.Property;
import com.kasa.estate_management.property.model.Unit;
import com.kasa.estate_management.property.model.UnitStatus;
import com.kasa.estate_management.support.ApiTestSupport;
import com.kasa.estate_management.support.TestApi.Response;
import com.kasa.estate_management.tenant.model.Tenant;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DirectoryQueryTest extends ApiTestSupport {

    @Test
    void tenantListShowsTheCurrentUnitAndWhetherTheyHaveALogin() {
        Staff admin = staff(Role.ADMIN);
        TenantFixture withLease = tenantWithInvoice("10000");

        Response found = api().send("GET", "/api/v1/tenants?q=" + phoneOf(withLease.tenantId()), admin.token(), null);
        assertThat(found.status()).isEqualTo(200);
        assertThat(found.body())
            .contains(withLease.tenantId().toString())
            .contains("\"hasLogin\":true")
            .contains("/ U1");

        Tenant lonely = tenantService.onboardTenant("No Lease Tenant", randomPhone(), null, null);
        Response none = api().send("GET", "/api/v1/tenants?q=" + phoneOf(lonely.getId()), admin.token(), null);
        assertThat(none.body())
            .contains(lonely.getId().toString())
            .contains("\"hasLogin\":false")
            .contains("\"currentUnits\":\"\"");
    }

    @Test
    void searchNarrowsTheTenantList() {
        Staff admin = staff(Role.ADMIN);
        TenantFixture a = tenantWithInvoice("10000");
        TenantFixture b = tenantWithInvoice("10000");

        Response response = api().send("GET", "/api/v1/tenants?q=" + phoneOf(a.tenantId()), admin.token(), null);

        assertThat(response.body())
            .contains(a.tenantId().toString())
            .doesNotContain(b.tenantId().toString());
    }

    @Test
    void leaseListFiltersByStatus() {
        Staff admin = staff(Role.ADMIN);
        TenantFixture tenant = tenantWithInvoice("10000");
        String leaseId = tenant.leaseId().toString();

        Response active = api().send("GET", "/api/v1/leases?status=ACTIVE", admin.token(), null);
        assertThat(active.status()).isEqualTo(200);
        assertThat(active.body()).contains(leaseId).contains("\"tenantName\":\"Test Tenant\"");
        assertThat(api().send("GET", "/api/v1/leases?status=ENDED", admin.token(), null).body())
            .doesNotContain(leaseId);

        leaseService.endLease(tenant.leaseId());

        assertThat(api().send("GET", "/api/v1/leases?status=ACTIVE", admin.token(), null).body())
            .doesNotContain(leaseId);
        assertThat(api().send("GET", "/api/v1/leases?status=ENDED", admin.token(), null).body())
            .contains(leaseId);
        assertThat(api().send("GET", "/api/v1/leases", admin.token(), null).body())
            .contains(leaseId);

        assertThat(api().send("GET", "/api/v1/leases?status=banana", admin.token(), null).status())
            .isEqualTo(400);
    }

    @Test
    void theListsAreClosedToCaretakersTenantsAndAnonymousVisitors() {
        Staff caretaker = staff(Role.CARETAKER);
        TenantFixture tenant = tenantWithInvoice("10000");

        for (String path : List.of("/api/v1/tenants", "/api/v1/leases")) {
            assertThat(api().send("GET", path, null, null).status()).isEqualTo(403);
            assertThat(api().send("GET", path, caretaker.token(), null).status()).isEqualTo(403);
            assertThat(api().send("GET", path, tenant.token(), null).status()).isEqualTo(403);
        }

        Staff accountant = staff(Role.ACCOUNTANT);
        assertThat(api().send("GET", "/api/v1/tenants", accountant.token(), null).status()).isEqualTo(200);
        assertThat(api().send("GET", "/api/v1/leases", accountant.token(), null).status()).isEqualTo(200);
    }

    @Test
    void aUnitUnderMaintenanceCannotBeLeased() {
        Property property = propertyService.createProperty("Maintenance Plaza " + UUID.randomUUID(), "Nairobi");
        Unit unit = unitService.addUnit(property.getId(), "M1", new BigDecimal("9000"), null);
        unitService.updateStatus(unit.getId(), UnitStatus.MAINTENANCE);
        Tenant tenant = tenantService.onboardTenant("Waiting Tenant", randomPhone(), null, null);

        assertThatThrownBy(() -> leaseService.createLease(
            unit.getId(), tenant.getId(), NOV, new BigDecimal("9000"), BigDecimal.ZERO))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("maintenance");
    }

    private String phoneOf(UUID tenantId) {
        return jdbc().sql("SELECT phone_number FROM tenants WHERE id = :id")
            .param("id", tenantId)
            .query(String.class)
            .single();
    }
}
