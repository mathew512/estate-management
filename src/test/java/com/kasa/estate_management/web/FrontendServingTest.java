package com.kasa.estate_management.web;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.support.ApiTestSupport;
import com.kasa.estate_management.support.TestApi.Response;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FrontendServingTest extends ApiTestSupport {

    @Test
    void thePublicSiteAndTheStaffAppAreServedWithoutLoggingIn() {
        Response home = api().send("GET", "/", null, null);
        assertThat(home.status()).isEqualTo(200);
        assertThat(home.body()).contains("id=\"home-page\"");

        for (String path : List.of("/units.html", "/contact.html", "/privacy.html", "/robots.txt",
            "/site/css/site.css", "/site/js/units.js", "/site/js/contact.js",
            "/site/img/logo.svg", "/site/img/logo-light.svg", "/site/img/mark.svg", "/site/img/hero.svg",
            "/site/img/hero.jpg", "/site/img/hero-small.jpg", "/site/img/city.jpg", "/site/img/banner.jpg")) {
            assertThat(api().send("GET", path, null, null).status()).as(path).isEqualTo(200);
        }

        Response app = api().send("GET", "/app/", null, null);
        assertThat(app.status()).isEqualTo(200);
        assertThat(app.body()).contains("<div id=\"app\">");
        assertThat(api().send("GET", "/app", null, null).status()).isEqualTo(200);
        assertThat(api().send("GET", "/app/js/app.js", null, null).status()).isEqualTo(200);
        assertThat(api().send("GET", "/app/css/app.css", null, null).status()).isEqualTo(200);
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
    void pathsThatAreNotPartOfTheSiteStayClosed() {
        assertThat(api().send("GET", "/nothing-here", null, null).status()).isEqualTo(403);
        assertThat(api().send("GET", "/api/v1/properties", null, null).status()).isEqualTo(403);
        // The staff app's files used to live at the root; that path is no longer served.
        assertThat(api().send("GET", "/js/app.js", null, null).status()).isEqualTo(403);
    }
}
