package com.kasa.estate_management.web;

import com.kasa.estate_management.support.ApiTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class StaticPagesTest extends ApiTestSupport {

    @Test
    void theStaffAppMayShowPicturesFetchedWithALogin() {
        assertThat(api().send("GET", "/app/", null, null).body()).contains("img-src 'self' data: blob:");
        assertThat(api().send("GET", "/app/js/views/unitMedia.js", null, null).status()).isEqualTo(200);
    }

    @Test
    void theHomesPageHasItsFiltersAndTheContactPageHasItsUnitNote() {
        String homes = api().send("GET", "/units.html", null, null).body();
        assertThat(homes).contains("id=\"results\"").contains("id=\"bedrooms\"").contains("id=\"max-rent\"");
        assertThat(api().send("GET", "/contact.html", null, null).body()).contains("id=\"unit-note\"");
        assertThat(api().send("GET", "/site/js/units.js", null, null).status()).isEqualTo(200);
    }
}
