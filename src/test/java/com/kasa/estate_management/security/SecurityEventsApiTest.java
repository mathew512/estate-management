package com.kasa.estate_management.security;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.support.ApiTestSupport;
import com.kasa.estate_management.support.TestApi.Response;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecurityEventsApiTest extends ApiTestSupport {

    @Autowired private SecurityEventService events;

    @Test
    void failedLoginsAreListedForAdministratorsWithTheAccountAndTheReason() {
        Staff admin = staff(Role.ADMIN);
        Staff caretaker = staff(Role.CARETAKER);
        String ghost = "ghost." + shortId() + "@example.com";

        assertThat(login(caretaker.email(), "WrongPassword1!").status()).isEqualTo(400);
        assertThat(login(ghost, "WrongPassword1!").status()).isEqualTo(400);

        Response list = api().send("GET", "/api/v1/security-events?kind=LOGIN_FAILED&limit=500", admin.token(), null);
        assertThat(list.status()).isEqualTo(200);
        assertThat(list.body())
            .contains(caretaker.email())
            .contains(ghost)
            .contains("\"detail\":\"Wrong password\"")
            .contains("\"detail\":\"Unknown email\"")
            .doesNotContain("WrongPassword1!");

        // A real account is linked by id and its email is not copied again; a stranger's typed email is kept as typed.
        assertThat(count("SELECT count(*) FROM security_events WHERE user_id = :id AND attempted_email IS NULL"
            + " AND ip_address IS NOT NULL", "id", caretaker.id())).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM security_events WHERE attempted_email = :id AND user_id IS NULL"
            + " AND ip_address IS NOT NULL", "id", ghost)).isEqualTo(1);
    }

    @Test
    void onlyAdministratorsCanReadTheSecurityLog() {
        String path = "/api/v1/security-events";
        String[] outsiders = {null, staff(Role.PROPERTY_MANAGER).token(), staff(Role.ACCOUNTANT).token(),
            staff(Role.CARETAKER).token(), tenantWithInvoice("10000").token()};

        for (String token : outsiders) {
            assertThat(api().send("GET", path, token, null).status()).isEqualTo(403);
        }
        assertThat(api().send("GET", path + "?kind=BANANA", staff(Role.ADMIN).token(), null).status()).isEqualTo(400);
    }

    @Test
    void oldEventsArePurgedAndAShortRetentionIsRefused() {
        String tag = shortId();
        String old = "old." + tag + "@example.com";
        String recent = "recent." + tag + "@example.com";
        insert(old, 100);
        insert(recent, 2);

        int purged = events.purgeOlderThan(90);

        assertThat(purged).isGreaterThanOrEqualTo(1);
        assertThat(count("SELECT count(*) FROM security_events WHERE attempted_email = :v", "v", old)).isZero();
        assertThat(count("SELECT count(*) FROM security_events WHERE attempted_email = :v", "v", recent)).isEqualTo(1);

        assertThatThrownBy(() -> events.purgeOlderThan(29))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("at least 30");
    }

    private Response login(String email, String password) {
        return api().send("POST", "/api/v1/auth/login", null,
            "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
    }

    private void insert(String email, int daysOld) {
        jdbc().sql("INSERT INTO security_events (kind, attempted_email, ip_address, detail, occurred_at)"
                + " VALUES ('LOGIN_FAILED', :email, '10.0.0.1', 'Unknown email',"
                + " now() - (CAST(:days AS integer) * interval '1 day'))")
            .param("email", email)
            .param("days", daysOld)
            .update();
    }

    private long count(String sql, String name, Object value) {
        return jdbc().sql(sql).param(name, value).query(Long.class).single();
    }
}
