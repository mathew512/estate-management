package com.kasa.estate_management.web;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.support.ApiTestSupport;
import com.kasa.estate_management.support.TestApi.Response;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FrontendServingTest extends ApiTestSupport {

    @Test
    void theWebAppIsServedWithoutLoggingIn() {
        Response page = api().send("GET", "/", null, null);
        assertThat(page.status()).isEqualTo(200);
        assertThat(page.body()).contains("<div id=\"app\">");

        assertThat(api().send("GET", "/js/app.js", null, null).status()).isEqualTo(200);
        assertThat(api().send("GET", "/css/app.css", null, null).status()).isEqualTo(200);
    }

    @Test
    void whoAmIRequiresALoginAndReturnsTheRole() {
        assertThat(api().send("GET", "/api/v1/auth/me", null, null).status()).isEqualTo(403);

        Staff caretaker = staff(Role.CARETAKER);
        Response me = api().send("GET", "/api/v1/auth/me", caretaker.token(), null);

        assertThat(me.status()).isEqualTo(200);
        assertThat(me.field("role")).isEqualTo("CARETAKER");
        assertThat(me.field("email")).isEqualTo(caretaker.email());
    }

    @Test
    void tenantsCanAskWhoTheyAreToo() {
        TenantFixture tenant = tenantWithInvoice("10000");

        Response me = api().send("GET", "/api/v1/auth/me", tenant.token(), null);

        assertThat(me.status()).isEqualTo(200);
        assertThat(me.field("role")).isEqualTo("TENANT");
    }

    @Test
    void pathsThatAreNotPartOfTheAppStayClosed() {
        assertThat(api().send("GET", "/nothing-here", null, null).status()).isEqualTo(403);
        assertThat(api().send("GET", "/api/v1/properties", null, null).status()).isEqualTo(403);
    }
}
