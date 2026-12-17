package com.kasa.estate_management.siteaccount;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.support.ApiTestSupport;
import com.kasa.estate_management.support.SiteHttp;
import com.kasa.estate_management.support.TestApi.Paged;
import com.kasa.estate_management.support.TestApi.Response;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SiteAdminAndResetApiTest extends ApiTestSupport {

    private static final String PASSWORD = "Correct-Horse-9";
    private static final String NEW_PASSWORD = "Brand-New-Pass-7";
    private static final String CODE = "123456";

    @Autowired private PasswordEncoder encoder;

    // ------------------------------------------------------------------ the administrator

    @Test
    void onlyAdministratorsCanSeeAndChangeWebsiteAccounts() {
        String email = "adm." + shortId() + "@example.com";
        String siteToken = register(email);
        String id = accountId(email);
        String password = "{\"newPassword\":\"" + NEW_PASSWORD + "\"}";

        for (String token : new String[] {null, staff(Role.PROPERTY_MANAGER).token(), staff(Role.ACCOUNTANT).token(),
            staff(Role.CARETAKER).token(), tenantWithInvoice("1000").token(), siteToken}) {
            assertThat(api().send("GET", "/api/v1/site-accounts", token, null).status()).isEqualTo(403);
            assertThat(api().send("POST", "/api/v1/site-accounts/" + id + "/password", token, password).status()).isEqualTo(403);
            assertThat(api().send("DELETE", "/api/v1/site-accounts/" + id, token, null).status()).isEqualTo(403);
        }
        assertThat(count("SELECT count(*) FROM site_accounts WHERE email = :v", email)).isEqualTo(1);

        Paged list = api().getPaged("/api/v1/site-accounts?q=" + email, staff(Role.ADMIN).token());
        assertThat(list.status()).isEqualTo(200);
        assertThat(list.total()).isEqualTo(1);
        assertThat(list.body()).contains(email).contains("\"enquiries\":0");
    }

    @Test
    void anAdministratorCanSetANewPasswordAndTheClientIsSignedOutEverywhere() {
        Staff admin = staff(Role.ADMIN);
        String email = "set." + shortId() + "@example.com";
        String oldToken = register(email);
        String id = accountId(email);
        String path = "/api/v1/site-accounts/" + id + "/password";

        assertThat(api().send("POST", path, admin.token(), "{\"newPassword\":\"short\"}").status()).isEqualTo(400);
        Response missing = api().send("POST", "/api/v1/site-accounts/" + UUID.randomUUID() + "/password", admin.token(),
            "{\"newPassword\":\"" + NEW_PASSWORD + "\"}");
        assertThat(missing.status()).isEqualTo(400);
        assertThat(missing.body()).contains("not found");

        assertThat(api().send("POST", path, admin.token(), "{\"newPassword\":\"" + NEW_PASSWORD + "\"}").status())
            .isEqualTo(204);

        assertThat(SiteHttp.send(port, "GET", "/api/v1/site/me", oldToken, null, null).status()).isEqualTo(401);
        assertThat(login(email, PASSWORD).status()).isEqualTo(400);
        assertThat(login(email, NEW_PASSWORD).status()).isEqualTo(200);
        assertThat(count("SELECT count(*) FROM audit_log WHERE entity_id = :v AND action = 'SITE_ACCOUNT_PASSWORD_RESET'", id))
            .isEqualTo(1);
    }

    @Test
    void anAdministratorCanDeleteAnAccountAndItsEnquiriesAreKeptWithoutTheLink() {
        Staff admin = staff(Role.ADMIN);
        String email = "del." + shortId() + "@example.com";
        String token = register(email);
        String id = accountId(email);
        String name = "Dee " + shortId();
        assertThat(SiteHttp.send(port, "POST", "/api/v1/site/enquiries", token, null,
            "{\"kind\":\"RENT\",\"fullName\":\"" + name + "\",\"phoneNumber\":\"0712345678\","
                + "\"message\":\"Is it available?\",\"consent\":true,\"website\":\"\"}").status()).isEqualTo(202);

        assertThat(api().send("DELETE", "/api/v1/site-accounts/" + id, admin.token(), null).status()).isEqualTo(204);

        assertThat(SiteHttp.send(port, "GET", "/api/v1/site/me", token, null, null).status()).isEqualTo(401);
        assertThat(login(email, PASSWORD).status()).isEqualTo(400);
        assertThat(count("SELECT count(*) FROM site_accounts WHERE email = :v", email)).isZero();
        assertThat(count("SELECT count(*) FROM enquiries WHERE full_name = :v AND site_account_id IS NULL", name)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM audit_log WHERE entity_id = :v AND action = 'SITE_ACCOUNT_DELETED'", id))
            .isEqualTo(1);

        Response again = api().send("DELETE", "/api/v1/site-accounts/" + id, admin.token(), null);
        assertThat(again.status()).isEqualTo(400);
        assertThat(again.body()).contains("not found");
    }

    @Test
    void clientsCanNoLongerDeleteTheirOwnAccount() {
        String email = "keep." + shortId() + "@example.com";
        String token = register(email);

        Response attempt = SiteHttp.send(port, "POST", "/api/v1/site/delete-account", token, null,
            "{\"password\":\"" + PASSWORD + "\"}");

        assertThat(attempt.status()).isIn(404, 405);
        assertThat(count("SELECT count(*) FROM site_accounts WHERE email = :v", email)).isEqualTo(1);
        assertThat(SiteHttp.send(port, "GET", "/api/v1/site/me", token, null, null).status()).isEqualTo(200);
    }

    // ------------------------------------------------------------------ the forgotten password

    @Test
    void aForgottenPasswordIsResetWithACodeAndTheCodeWorksOnce() {
        String email = "forgot." + shortId() + "@example.com";
        String oldToken = register(email);
        String id = accountId(email);

        assertThat(confirm(email, "abc", NEW_PASSWORD).status()).isEqualTo(400); // not even a code

        Response requested = requestCode(email);
        assertThat(requested.status()).isEqualTo(202);
        assertThat(count("SELECT count(*) FROM site_password_resets WHERE account_id = CAST(:v AS uuid)", id)).isEqualTo(1);
        knownCode(id);

        Response wrong = confirm(email, "654321", NEW_PASSWORD);
        assertThat(wrong.status()).isEqualTo(400);
        assertThat(wrong.body()).contains("not right or has expired");
        assertThat(login(email, PASSWORD).status()).isEqualTo(200); // nothing changed

        assertThat(confirm(email, " " + CODE + " ", NEW_PASSWORD).status()).isEqualTo(200);

        assertThat(login(email, NEW_PASSWORD).status()).isEqualTo(200);
        assertThat(login(email, PASSWORD).status()).isEqualTo(400);
        assertThat(SiteHttp.send(port, "GET", "/api/v1/site/me", oldToken, null, null).status()).isEqualTo(401);
        assertThat(confirm(email, CODE, "Yet-Another-Pass-5").status()).isEqualTo(400); // a code works once
        assertThat(count("SELECT count(*) FROM audit_log WHERE entity_id = :v AND action = 'SITE_ACCOUNT_PASSWORD_RESET_BY_CODE'", id))
            .isEqualTo(1);
    }

    @Test
    void askingForACodeGivesTheSameAnswerWhetherOrNotTheEmailHasAnAccount() {
        String known = "known." + shortId() + "@example.com";
        register(known);
        long before = count("SELECT count(*) FROM site_password_resets", null);

        Response forKnown = requestCode(known);
        Response forUnknown = requestCode("nobody." + shortId() + "@example.com");

        assertThat(forKnown.status()).isEqualTo(202);
        assertThat(forUnknown.status()).isEqualTo(202);
        assertThat(forUnknown.field("message")).isEqualTo(forKnown.field("message"));
        assertThat(count("SELECT count(*) FROM site_password_resets", null)).isEqualTo(before + 1); // only the real one
        assertThat(confirm("nobody." + shortId() + "@example.com", CODE, NEW_PASSWORD).status()).isEqualTo(400);
    }

    @Test
    void atMostThreeCodesAreIssuedAnHourAndACodeLocksAfterFiveWrongGuesses() {
        String email = "lock." + shortId() + "@example.com";
        register(email);
        String id = accountId(email);

        for (int i = 0; i < 4; i++) {
            assertThat(requestCode(email).status()).isEqualTo(202);
        }
        assertThat(count("SELECT count(*) FROM site_password_resets WHERE account_id = CAST(:v AS uuid)", id)).isEqualTo(3);

        knownCode(id);
        for (int i = 0; i < 5; i++) {
            assertThat(confirm(email, "000000", NEW_PASSWORD).status()).isEqualTo(400);
        }
        assertThat(confirm(email, CODE, NEW_PASSWORD).status()).isEqualTo(400); // locked, even with the right code
        assertThat(login(email, PASSWORD).status()).isEqualTo(200);
    }

    @Test
    void anExpiredCodeIsRefused() {
        String email = "late." + shortId() + "@example.com";
        register(email);
        String id = accountId(email);
        requestCode(email);
        knownCode(id);
        jdbc().sql("UPDATE site_password_resets SET expires_at = now() - interval '1 minute' WHERE account_id = CAST(:a AS uuid)")
            .param("a", id).update();

        assertThat(confirm(email, CODE, NEW_PASSWORD).status()).isEqualTo(400);
        assertThat(login(email, PASSWORD).status()).isEqualTo(200);
    }

    // ------------------------------------------------------------------ helpers

    private String register(String email) {
        Response created = SiteHttp.send(port, "POST", "/api/v1/site/register", null, null,
            "{\"fullName\":\"Test Client\",\"email\":\"" + email + "\",\"phoneNumber\":\"0712345678\","
                + "\"password\":\"" + PASSWORD + "\",\"consent\":true}");
        assertThat(created.status()).isEqualTo(201);
        return created.field("token");
    }

    private Response login(String email, String password) {
        return SiteHttp.send(port, "POST", "/api/v1/site/login", null, null,
            "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
    }

    private Response requestCode(String email) {
        return SiteHttp.send(port, "POST", "/api/v1/site/password-reset/request", null, null,
            "{\"email\":\"" + email + "\"}");
    }

    private Response confirm(String email, String code, String newPassword) {
        return SiteHttp.send(port, "POST", "/api/v1/site/password-reset/confirm", null, null,
            "{\"email\":\"" + email + "\",\"code\":\"" + code + "\",\"newPassword\":\"" + newPassword + "\"}");
    }

    /** The real code goes out by SMS, so the tests replace it with one they know. */
    private void knownCode(String accountId) {
        jdbc().sql("UPDATE site_password_resets SET code_hash = :h WHERE account_id = CAST(:a AS uuid)")
            .param("h", encoder.encode(CODE))
            .param("a", accountId)
            .update();
    }

    private String accountId(String email) {
        return jdbc().sql("SELECT CAST(id AS text) FROM site_accounts WHERE email = :e").param("e", email.toLowerCase())
            .query(String.class).single();
    }

    private long count(String sql, String value) {
        var spec = jdbc().sql(sql);
        if (value != null) {
            spec = spec.param("v", value);
        }
        return spec.query(Long.class).single();
    }
}
