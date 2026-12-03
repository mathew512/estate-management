package com.kasa.estate_management.auth;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.support.ApiTestSupport;
import com.kasa.estate_management.support.TestApi.Response;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class UserAdminApiTest extends ApiTestSupport {

    private static final String NEW_PASSWORD = "BrandNewPass456!";
    private static final String PROPERTIES = "/api/v1/properties";

    @Test
    void theStaffListHoldsStaffOnlyAndIsForAdministratorsOnly() {
        Staff admin = staff(Role.ADMIN);
        Staff caretaker = staff(Role.CARETAKER);
        TenantFixture tenant = tenantWithInvoice("10000");

        Response list = api().send("GET", "/api/v1/users", admin.token(), null);
        assertThat(list.status()).isEqualTo(200);
        assertThat(list.body())
            .contains(admin.email())
            .contains(caretaker.email())
            .doesNotContain(tenant.email());

        for (String token : new String[] {null, caretaker.token(), staff(Role.PROPERTY_MANAGER).token(), tenant.token()}) {
            assertThat(api().send("GET", "/api/v1/users", token, null).status()).isEqualTo(403);
        }
    }

    @Test
    void anAdministratorCanCreateStaffButNotTenantsOrWeakPasswords() {
        Staff admin = staff(Role.ADMIN);
        String email = "newhire." + shortId() + "@example.com";
        String password = "A-Strong-Passw0rd";

        Response created = api().send("POST", "/api/v1/users", admin.token(), create(email, password, "ACCOUNTANT"));
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.field("role")).isEqualTo("ACCOUNTANT");
        assertThat(api().login(email, password)).isNotBlank();

        Response duplicate = api().send("POST", "/api/v1/users", admin.token(), create(email, password, "ACCOUNTANT"));
        assertThat(duplicate.status()).isEqualTo(400);
        assertThat(duplicate.body()).contains("already registered");

        Response tenantRole = api().send("POST", "/api/v1/users", admin.token(),
            create("t." + shortId() + "@example.com", password, "TENANT"));
        assertThat(tenantRole.status()).isEqualTo(400);
        assertThat(tenantRole.body()).contains("Tenants screen");

        Response weak = api().send("POST", "/api/v1/users", admin.token(),
            create("w." + shortId() + "@example.com", "short-pass1", "CARETAKER"));
        assertThat(weak.status()).isEqualTo(400);
        assertThat(weak.body()).contains("at least 12");
    }

    @Test
    void deactivatingAnAccountStopsItsExistingLoginImmediatelyAndItStaysDeadAfterReactivation() {
        Staff admin = staff(Role.ADMIN);
        Staff caretaker = staff(Role.CARETAKER);
        String path = "/api/v1/users/" + caretaker.id() + "/active";

        assertThat(api().send("GET", PROPERTIES, caretaker.token(), null).status()).isEqualTo(200);

        assertThat(api().send("PATCH", path, admin.token(), "{\"active\":false}").status()).isEqualTo(200);
        assertThat(api().send("GET", PROPERTIES, caretaker.token(), null).status()).isEqualTo(403);

        Response blocked = api().send("POST", "/api/v1/auth/login", null, loginJson(caretaker.email(), PASSWORD));
        assertThat(blocked.status()).isEqualTo(400);
        assertThat(blocked.body()).contains("disabled");

        assertThat(api().send("PATCH", path, admin.token(), "{\"active\":true}").status()).isEqualTo(200);
        // The login from before the deactivation does not come back to life.
        assertThat(api().send("GET", PROPERTIES, caretaker.token(), null).status()).isEqualTo(403);
        String fresh = api().login(caretaker.email(), PASSWORD);
        assertThat(api().send("GET", PROPERTIES, fresh, null).status()).isEqualTo(200);

        long entries = jdbc()
            .sql("SELECT count(*) FROM audit_log WHERE entity_id = :id AND action = :action")
            .param("id", caretaker.id().toString())
            .param("action", "USER_DEACTIVATED")
            .query(Long.class)
            .single();
        assertThat(entries).isEqualTo(1);
    }

    @Test
    void anAdministratorCannotDeactivateThemselvesOrManageATenantLogin() {
        Staff admin = staff(Role.ADMIN);
        TenantFixture tenant = tenantWithInvoice("10000");

        Response self = api().send("PATCH", "/api/v1/users/" + admin.id() + "/active", admin.token(), "{\"active\":false}");
        assertThat(self.status()).isEqualTo(400);
        assertThat(self.body()).contains("own account");
        assertThat(api().send("GET", "/api/v1/auth/me", admin.token(), null).status()).isEqualTo(200);

        String tenantUserId = jdbc().sql("SELECT cast(user_id AS text) FROM tenants WHERE id = :id")
            .param("id", tenant.tenantId())
            .query(String.class)
            .single();
        Response other = api().send("PATCH", "/api/v1/users/" + UUID.fromString(tenantUserId) + "/active",
            admin.token(), "{\"active\":false}");
        assertThat(other.status()).isEqualTo(400);
        assertThat(other.body()).contains("tenant record");
        assertThat(api().send("GET", "/api/v1/me/invoices", tenant.token(), null).status()).isEqualTo(200);
    }

    @Test
    void anAdministratorCanResetAStaffPasswordAndTheOldLoginsDie() {
        Staff admin = staff(Role.ADMIN);
        Staff caretaker = staff(Role.CARETAKER);
        String path = "/api/v1/users/" + caretaker.id() + "/password";

        assertThat(api().send("POST", path, admin.token(), passwordJson("short")).status()).isEqualTo(400);
        assertThat(api().send("POST", "/api/v1/users/" + admin.id() + "/password", admin.token(),
            passwordJson(NEW_PASSWORD)).status()).isEqualTo(400);

        assertThat(api().send("POST", path, admin.token(), passwordJson(NEW_PASSWORD)).status()).isEqualTo(200);

        assertThat(api().send("GET", PROPERTIES, caretaker.token(), null).status()).isEqualTo(403);
        assertThat(api().send("POST", "/api/v1/auth/login", null, loginJson(caretaker.email(), PASSWORD)).status())
            .isEqualTo(400);
        assertThat(api().login(caretaker.email(), NEW_PASSWORD)).isNotBlank();
    }

    @Test
    void changingYourOwnPasswordNeedsTheCurrentOneAndKeepsOnlyTheNewLogin() {
        Staff caretaker = staff(Role.CARETAKER);
        String path = "/api/v1/account/password";

        assertThat(api().send("POST", path, null, changeJson(PASSWORD, NEW_PASSWORD)).status()).isEqualTo(403);

        Response wrong = api().send("POST", path, caretaker.token(), changeJson("WrongPassword1!", NEW_PASSWORD));
        assertThat(wrong.status()).isEqualTo(400);
        assertThat(wrong.body()).contains("current password is incorrect");
        assertThat(api().send("POST", path, caretaker.token(), changeJson(PASSWORD, "short")).status()).isEqualTo(400);
        assertThat(api().send("POST", path, caretaker.token(), changeJson(PASSWORD, PASSWORD)).status()).isEqualTo(400);

        Response changed = api().send("POST", path, caretaker.token(), changeJson(PASSWORD, NEW_PASSWORD));
        assertThat(changed.status()).isEqualTo(200);
        String newToken = changed.field("token");
        assertThat(newToken).isNotBlank();

        assertThat(api().send("GET", PROPERTIES, newToken, null).status()).isEqualTo(200);
        assertThat(api().send("GET", PROPERTIES, caretaker.token(), null).status()).isEqualTo(403);
        assertThat(api().send("POST", "/api/v1/auth/login", null, loginJson(caretaker.email(), PASSWORD)).status())
            .isEqualTo(400);
        assertThat(api().login(caretaker.email(), NEW_PASSWORD)).isNotBlank();
    }

    @Test
    void aTenantPasswordResetBySmsEndsTheirOldLogins() {
        TenantFixture tenant = tenantWithInvoice("10000");
        String phone = jdbc().sql("SELECT phone_number FROM tenants WHERE id = :id")
            .param("id", tenant.tenantId())
            .query(String.class)
            .single();
        String recipient = "+254" + phone.substring(1);

        assertThat(api().send("GET", "/api/v1/me/invoices", tenant.token(), null).status()).isEqualTo(200);
        assertThat(api().send("POST", "/api/v1/auth/password-reset/request", null,
            "{\"phoneNumber\":\"" + phone + "\"}").status()).isEqualTo(202);

        // The test profile pauses the sender, so the code is still readable in the waiting message.
        String message = jdbc()
            .sql("SELECT body FROM notifications WHERE type = 'PASSWORD_RESET' AND recipient = :r "
                + "ORDER BY created_at DESC LIMIT 1")
            .param("r", recipient)
            .query(String.class)
            .single();
        Matcher matcher = Pattern.compile("\\b(\\d{6})\\b").matcher(message);
        assertThat(matcher.find()).as("a six digit code in the message").isTrue();

        Response reset = api().send("POST", "/api/v1/auth/password-reset/confirm", null,
            "{\"phoneNumber\":\"" + phone + "\",\"code\":\"" + matcher.group(1)
                + "\",\"newPassword\":\"" + NEW_PASSWORD + "\"}");
        assertThat(reset.status()).isEqualTo(200);

        assertThat(api().send("GET", "/api/v1/me/invoices", tenant.token(), null).status()).isEqualTo(403);
        assertThat(api().login(tenant.email(), NEW_PASSWORD)).isNotBlank();
    }

    private static String create(String email, String password, String role) {
        return "{\"fullName\":\"New Hire\",\"email\":\"" + email + "\",\"password\":\"" + password
            + "\",\"role\":\"" + role + "\"}";
    }

    private static String loginJson(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    private static String passwordJson(String newPassword) {
        return "{\"newPassword\":\"" + newPassword + "\"}";
    }

    private static String changeJson(String current, String next) {
        return "{\"currentPassword\":\"" + current + "\",\"newPassword\":\"" + next + "\"}";
    }
}
