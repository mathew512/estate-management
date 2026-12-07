package com.kasa.estate_management.audit;

import com.kasa.estate_management.audit.model.AuditAction;
import com.kasa.estate_management.audit.service.AuditService;
import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.support.ApiTestSupport;
import com.kasa.estate_management.support.TestApi.Response;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AuditPrivacyTest extends ApiTestSupport {

    @Autowired private AuditService auditService;

    @Test
    void noEmailAddressOrNameIsEverWrittenToTheAuditLogButAdministratorsStillSeeThemWhenReading() {
        Staff admin = staff(Role.ADMIN);
        String email = "privacy." + shortId() + "@example.com";

        Response created = api().send("POST", "/api/v1/users", admin.token(),
            "{\"fullName\":\"Privacy Check\",\"email\":\"" + email + "\",\"password\":\"A-Strong-Passw0rd\",\"role\":\"CARETAKER\"}");
        assertThat(created.status()).isEqualTo(201);
        String id = created.field("id");
        String path = "/api/v1/users/" + id;

        assertThat(api().send("PATCH", path + "/active", admin.token(), "{\"active\":false}").status()).isEqualTo(200);
        assertThat(api().send("PATCH", path + "/active", admin.token(), "{\"active\":true}").status()).isEqualTo(200);
        assertThat(api().send("POST", path + "/password", admin.token(), "{\"newPassword\":\"Another-Passw0rd!\"}").status())
            .isEqualTo(200);
        assertThat(api().send("POST", "/api/v1/auth/login", null,
            "{\"email\":\"" + email + "\",\"password\":\"WrongPassword1!\"}").status()).isEqualTo(400);
        String token = api().login(email, "Another-Passw0rd!");
        assertThat(api().send("POST", "/api/v1/account/password", token,
            "{\"currentPassword\":\"Another-Passw0rd!\",\"newPassword\":\"Third-Passw0rd!!\"}").status()).isEqualTo(200);

        TenantFixture tenant = tenantWithInvoice("10000");
        String complaintId = api().send("POST", "/api/v1/me/complaints", tenant.token(),
            "{\"category\":\"SECURITY\",\"title\":\"Gate\",\"description\":\"Broken gate.\"}").field("id");
        assertThat(api().send("PATCH", "/api/v1/complaints/" + complaintId + "/assign", admin.token(),
            "{\"staffUserId\":\"" + id + "\"}").status()).isEqualTo(200);

        // Nothing personal reached the permanent table: no email, no address, only a kind of actor.
        assertThat(count("SELECT count(*) FROM audit_log WHERE summary ~ '@'")).isZero();
        assertThat(count("SELECT count(*) FROM audit_log WHERE actor_label !~ '^(USER|SYSTEM|UNKNOWN)$'")).isZero();
        assertThat(count("SELECT count(*) FROM audit_log WHERE summary ~ '[0-9]+[.][0-9]+[.][0-9]+[.][0-9]+'")).isZero();

        // Administrators still see who was involved, because it is looked up when the log is read.
        Response userLog = api().send("GET", "/api/v1/audit?entityType=USER&entityId=" + id + "&limit=500",
            admin.token(), null);
        assertThat(userLog.body())
            .contains("\"entityLabel\":\"" + email + "\"")
            .contains("Deactivated the account")
            .contains("Reset the password")
            .contains("Changed their own password")
            .doesNotContain("of " + email);

        Response assignLog = api().send("GET", "/api/v1/audit?action=COMPLAINT_ASSIGNED&entityId=" + complaintId,
            admin.token(), null);
        assertThat(assignLog.body())
            .contains("\"subject\":\"" + email + "\"")
            .contains("Assigned to a staff member");
    }

    @Test
    void erasingAnAccountLeavesTheLogWithNothingPersonalInIt() {
        Staff admin = staff(Role.ADMIN);
        Staff caretaker = staff(Role.CARETAKER);
        auditService.recordAs(caretaker.id(), "CARETAKER", AuditAction.LOGIN_SUCCESS, "USER", caretaker.id(), "Logged in");

        String byActor = "/api/v1/audit?actorId=" + caretaker.id();
        String byRecord = "/api/v1/audit?entityType=USER&entityId=" + caretaker.id();
        assertThat(api().send("GET", byActor, admin.token(), null).body()).contains(caretaker.email());
        assertThat(api().send("GET", byRecord, admin.token(), null).body()).contains(caretaker.email());

        assertThat(jdbc().sql("DELETE FROM users WHERE id = :id").param("id", caretaker.id()).update()).isEqualTo(1);

        Response actorEntries = api().send("GET", byActor, admin.token(), null);
        assertThat(actorEntries.status()).isEqualTo(200);
        assertThat(actorEntries.body()).contains("\"actor\":\"(removed account)\"").doesNotContain(caretaker.email());

        Response recordEntries = api().send("GET", byRecord, admin.token(), null);
        assertThat(recordEntries.body()).contains("\"entityLabel\":\"(removed account)\"").doesNotContain(caretaker.email());
    }

    @Test
    void anEmailThatSlipsIntoASummaryIsRemovedBeforeItIsStored() {
        UUID record = UUID.randomUUID();

        auditService.recordAs(null, null, AuditAction.UNIT_CREATED, "UNIT", record,
            "Mentioned oops@example.com by mistake");

        String stored = jdbc().sql("SELECT summary FROM audit_log WHERE entity_id = :id")
            .param("id", record.toString())
            .query(String.class)
            .single();
        assertThat(stored).isEqualTo("Mentioned [email removed] by mistake");
    }

    private long count(String sql) {
        return jdbc().sql(sql).query(Long.class).single();
    }
}
