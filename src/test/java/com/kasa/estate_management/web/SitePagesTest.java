package com.kasa.estate_management.web;

import com.kasa.estate_management.support.ApiTestSupport;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SitePagesTest extends ApiTestSupport {

    private static final List<String> PAGES = List.of("/", "/units.html", "/contact.html", "/privacy.html", "/account.html");

    @Test
    void everyPublicPageOffersToCreateAnAccountAndNeverLinksToTheLogin() {
        for (String page : PAGES) {
            String body = api().send("GET", page, null, null).body();
            assertThat(body).as(page).contains("id=\"account-link\"").contains("Create account")
                .contains("/site/js/nav.js");
            assertThat(body).as(page).doesNotContain("href=\"/app/\"").doesNotContain("Log in");
        }
    }

    @Test
    void theFooterShowsTheRealContactDetailsAndNoPlaceholderIsLeft() {
        for (String page : PAGES) {
            String body = api().send("GET", page, null, null).body();
            assertThat(body).as(page).contains("tel:+254717189463").contains("mailto:kasa.estate1@gmail.com")
                .contains("Remote, serving Nairobi")
                .doesNotContain("class=\"todo\"").doesNotContain("REPLACE");
        }
    }

    @Test
    void theAccountPageItsScriptsAndTheUnderlineFreeFooterLinksAreServed() {
        String account = api().send("GET", "/account.html", null, null).body();
        assertThat(account).contains("id=\"create-form\"").contains("id=\"signin-form\"").contains("id=\"reset-form\"").doesNotContain("id=\"delete-form\"");

        for (String file : List.of("/site/js/siteauth.js", "/site/js/nav.js", "/site/js/account.js")) {
            assertThat(api().send("GET", file, null, null).status()).as(file).isEqualTo(200);
        }
        assertThat(api().send("GET", "/site/css/site.css", null, null).body())
            .contains(".site-footer a { text-decoration: none; }");
        assertThat(api().send("GET", "/contact.html", null, null).body()).contains("id=\"signin-note\"");
        assertThat(api().send("GET", "/site/js/units.js", null, null).body()).contains("enquireHref");
        assertThat(api().send("GET", "/privacy.html", null, null).body()).contains("Website accounts");
    }
}
