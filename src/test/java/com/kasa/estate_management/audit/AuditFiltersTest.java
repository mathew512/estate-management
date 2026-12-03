package com.kasa.estate_management.audit;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.support.ApiTestSupport;
import com.kasa.estate_management.support.TestApi.Response;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

class AuditFiltersTest extends ApiTestSupport {

    @Test
    void theFilterListsHoldEveryActionAndTheRecordTypesInTheLog() {
        Staff admin = staff(Role.ADMIN); // creating and logging in a user writes audit entries

        Response response = api().send("GET", "/api/v1/audit/filters", admin.token(), null);

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body())
            .contains("\"LOGIN_SUCCESS\"")
            .contains("\"USER_CREATED\"")
            .contains("\"PAYMENT_RECORDED\"")
            .contains("\"entityTypes\":[")
            .contains("\"USER\"");
    }

    @Test
    void onlyAdministratorsCanReadTheFilterLists() {
        assertThat(api().send("GET", "/api/v1/audit/filters", null, null).status()).isEqualTo(403);
        assertThat(api().send("GET", "/api/v1/audit/filters", staff(Role.CARETAKER).token(), null).status())
            .isEqualTo(403);
        assertThat(api().send("GET", "/api/v1/audit/filters", staff(Role.ACCOUNTANT).token(), null).status())
            .isEqualTo(403);
        assertThat(api().send("GET", "/api/v1/audit/filters", tenantWithInvoice("10000").token(), null).status())
            .isEqualTo(403);
    }

    @Test
    void theDateFilterTheScreenUsesNarrowsByDay() {
        Staff admin = staff(Role.ADMIN);
        String today = LocalDate.now(ZoneId.of("Africa/Nairobi")).toString();

        Response todays = api().send("GET",
            "/api/v1/audit?action=USER_CREATED&from=" + today + "&to=" + today + "&limit=500", admin.token(), null);
        assertThat(todays.status()).isEqualTo(200);
        assertThat(todays.body()).contains(admin.email());

        Response past = api().send("GET",
            "/api/v1/audit?action=USER_CREATED&to=2000-01-01", admin.token(), null);
        assertThat(past.status()).isEqualTo(200);
        assertThat(past.body()).isEqualTo("[]");
    }
}
