package com.kasa.estate_management.maintenance;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.support.ApiTestSupport;
import com.kasa.estate_management.support.TestApi.Response;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Each filter ends the SQL differently, so each is tried alone. A filter that ends with a bare
 * parameter once glued itself to the ORDER BY that followed it and returned an error.
 */
class ComplaintFilterTest extends ApiTestSupport {

    @Test
    void everyFilterWorksOnItsOwnAndTogether() {
        Staff admin = staff(Role.ADMIN);
        Staff caretaker = staff(Role.CARETAKER);
        TenantFixture tenant = tenantWithInvoice("10000");
        String id = fileComplaint(tenant, "Solo-" + shortId());
        String unit = tenant.unitId().toString();

        assertThat(api().send("GET", "/api/v1/complaints", admin.token(), null).status()).isEqualTo(200);
        assertThat(api().send("GET", "/api/v1/complaints?open=true", admin.token(), null).status()).isEqualTo(200);
        assertThat(api().send("GET", "/api/v1/complaints?status=PENDING", admin.token(), null).status()).isEqualTo(200);

        Response byUnit = api().send("GET", "/api/v1/complaints?unitId=" + unit, admin.token(), null);
        assertThat(byUnit.status()).isEqualTo(200);
        assertThat(byUnit.body()).contains(id);

        Response together = api().send("GET", "/api/v1/complaints?status=PENDING&unitId=" + unit, admin.token(), null);
        assertThat(together.status()).isEqualTo(200);
        assertThat(together.body()).contains(id);

        assertThat(api().send("GET", "/api/v1/complaints?status=CLOSED&unitId=" + unit, admin.token(), null).body())
            .doesNotContain(id);

        // A caretaker's own list is the assignee filter on its own.
        Response assign = api().send("PATCH", "/api/v1/complaints/" + id + "/assign", admin.token(),
            "{\"staffUserId\":\"" + caretaker.id() + "\"}");
        assertThat(assign.status()).isEqualTo(200);

        Response mine = api().send("GET", "/api/v1/complaints/mine", caretaker.token(), null);
        assertThat(mine.status()).isEqualTo(200);
        assertThat(mine.body()).contains(id);
    }

    private String fileComplaint(TenantFixture tenant, String title) {
        Response created = api().send("POST", "/api/v1/me/complaints", tenant.token(),
            "{\"category\":\"SECURITY\",\"title\":\"" + title + "\",\"description\":\"The gate lock is broken.\"}");
        assertThat(created.status()).isEqualTo(201);
        return created.field("id");
    }
}
