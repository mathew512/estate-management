package com.kasa.estate_management.web;

import com.kasa.estate_management.support.ApiTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SeasonTest extends ApiTestSupport {

    @Test
    void theChristmasFilesAreServedAndLoadedByTheWebsiteAndTheStaffApp() {
        assertThat(api().send("GET", "/site/js/season.js", null, null).body())
            .contains("isChristmasSeason").contains("month === 11");
        assertThat(api().send("GET", "/site/img/xmas-tree.svg", null, null).body()).contains("<svg");
        assertThat(api().send("GET", "/app/js/season.js", null, null).status()).isEqualTo(200);

        assertThat(api().send("GET", "/site/js/nav.js", null, null).body()).contains("season.js");
        assertThat(api().send("GET", "/app/", null, null).body()).contains("/app/js/season.js");
    }
}
