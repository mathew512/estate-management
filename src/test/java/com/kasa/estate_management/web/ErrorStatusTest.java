package com.kasa.estate_management.web;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.support.ApiTestSupport;
import com.kasa.estate_management.support.TestApi.Response;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ErrorStatusTest extends ApiTestSupport {

    @Test
    void aMissingFileIsNotFoundNotAServerError() {
        Response response = api().send("GET", "/site/img/definitely-missing.jpg", null, null);

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.body()).contains("Not found");
    }

    @Test
    void anUnsupportedActionIsMethodNotAllowedNotAServerError() {
        Staff admin = staff(Role.ADMIN);

        Response response = api().send("DELETE", "/api/v1/properties", admin.token(), null);

        assertThat(response.status()).isEqualTo(405);
    }
}
