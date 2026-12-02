package com.kasa.estate_management.billing;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.support.ApiTestSupport;
import com.kasa.estate_management.support.TestApi.Response;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class MeterReadingApiTest extends ApiTestSupport {

    @Test
    void theHistoryIsNewestFirstWithThePreviousReadingAndTheCharge() {
        Staff caretaker = staff(Role.CARETAKER);
        UUID unit = tenantWithInvoice("10000").unitId();

        assertThat(postReading(caretaker, unit, 100, 50, "2026-11-01").status()).isEqualTo(201);
        assertThat(postReading(caretaker, unit, 140, 50, "2026-11-08").status()).isEqualTo(201);

        Response history = api().send("GET", "/api/v1/meter-readings?unitId=" + unit, caretaker.token(), null);
        assertThat(history.status()).isEqualTo(200);

        String body = history.body();
        int newest = body.indexOf("\"currentReading\":140.00");
        int oldest = body.indexOf("\"currentReading\":100.00");
        assertThat(newest).isGreaterThanOrEqualTo(0);
        assertThat(oldest).isGreaterThan(newest);
        assertThat(body)
            .contains("\"previousReading\":100.00")
            .contains("\"totalCharge\":2000.00")
            .contains("\"totalCharge\":5000.00");
    }

    @Test
    void aReadingCannotGoBackwards() {
        Staff caretaker = staff(Role.CARETAKER);
        UUID unit = tenantWithInvoice("10000").unitId();

        assertThat(postReading(caretaker, unit, 100, 50, "2026-11-01").status()).isEqualTo(201);

        Response lower = postReading(caretaker, unit, 90, 50, "2026-11-08");
        assertThat(lower.status()).isEqualTo(400);
        assertThat(lower.body()).contains("cannot be less");
    }

    @Test
    void anUnknownUnitHasNoReadingsAndTheUnitIsRequired() {
        Staff admin = staff(Role.ADMIN);

        Response none = api().send("GET", "/api/v1/meter-readings?unitId=" + UUID.randomUUID(), admin.token(), null);
        assertThat(none.status()).isEqualTo(200);
        assertThat(none.body()).isEqualTo("[]");

        Response missing = api().send("GET", "/api/v1/meter-readings", admin.token(), null);
        assertThat(missing.status()).isEqualTo(400);
        assertThat(missing.body()).contains("unitId is required");
    }

    @Test
    void onlyFieldAndManagementStaffCanReadMeterReadings() {
        TenantFixture tenant = tenantWithInvoice("10000");
        String path = "/api/v1/meter-readings?unitId=" + tenant.unitId();

        assertThat(api().send("GET", path, null, null).status()).isEqualTo(403);
        assertThat(api().send("GET", path, tenant.token(), null).status()).isEqualTo(403);
        assertThat(api().send("GET", path, staff(Role.ACCOUNTANT).token(), null).status()).isEqualTo(403);

        for (Role allowed : new Role[] {Role.CARETAKER, Role.PROPERTY_MANAGER, Role.ADMIN}) {
            assertThat(api().send("GET", path, staff(allowed).token(), null).status()).isEqualTo(200);
        }
    }

    private Response postReading(Staff by, UUID unit, int current, int rate, String date) {
        return api().send("POST", "/api/v1/meter-readings", by.token(),
            "{\"unitId\":\"" + unit + "\",\"currentReading\":" + current + ",\"ratePerUnit\":" + rate
                + ",\"readingDate\":\"" + date + "\"}");
    }
}
