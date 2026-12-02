package com.kasa.estate_management.maintenance;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.support.ApiTestSupport;
import com.kasa.estate_management.support.TestApi.Response;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ComplaintManagementTest extends ApiTestSupport {

    private static final String DESCRIPTION = "The gate lock is broken.";

    @Test
    void theStaffListShowsPropertyTenantAndAssigneeAndCanBeFiltered() {
        Staff admin = staff(Role.ADMIN);
        Staff caretaker = staff(Role.CARETAKER);
        TenantFixture tenant = tenantWithInvoice("10000");
        String title = "Leak-" + shortId();
        String id = fileComplaint(tenant, title);
        String path = "/api/v1/complaints?q=" + title;

        Response before = api().send("GET", path, admin.token(), null);
        assertThat(before.status()).isEqualTo(200);
        assertThat(before.body())
            .contains(id)
            .contains("\"propertyName\":\"Test Plaza ")
            .contains("\"tenantName\":\"Test Tenant\"")
            .contains("\"assignedToName\":null")
            .contains("\"status\":\"PENDING\"");

        assertThat(assign(admin, id, caretaker).status()).isEqualTo(200);

        Response after = api().send("GET", path, admin.token(), null);
        assertThat(after.body())
            .contains("\"assignedToName\":\"Test CARETAKER\"")
            .contains("\"status\":\"IN_PROGRESS\"");

        assertThat(api().send("GET", path + "&open=true", admin.token(), null).body()).contains(id);
        assertThat(api().send("GET", path + "&status=CLOSED", admin.token(), null).body()).doesNotContain(id);
        assertThat(api().send("GET", path + "&status=banana", admin.token(), null).status()).isEqualTo(400);
    }

    @Test
    void aCaretakersOwnListHoldsOnlyWhatIsAssignedToThem() {
        Staff admin = staff(Role.ADMIN);
        Staff caretaker = staff(Role.CARETAKER);
        TenantFixture tenant = tenantWithInvoice("10000");
        String mine = fileComplaint(tenant, "Mine-" + shortId());
        String other = fileComplaint(tenant, "Other-" + shortId());

        assertThat(assign(admin, mine, caretaker).status()).isEqualTo(200);

        Response list = api().send("GET", "/api/v1/complaints/mine", caretaker.token(), null);
        assertThat(list.status()).isEqualTo(200);
        assertThat(list.body()).contains(mine).doesNotContain(other);
    }

    @Test
    void onlyActiveWorkingStaffCanBeAssignedAndOnlyManagersCanSeeTheList() {
        Staff admin = staff(Role.ADMIN);
        Staff manager = staff(Role.PROPERTY_MANAGER);
        Staff caretaker = staff(Role.CARETAKER);
        Staff accountant = staff(Role.ACCOUNTANT);
        Staff disabled = staff(Role.CARETAKER);
        jdbc().sql("UPDATE users SET is_active = false WHERE id = :id").param("id", disabled.id()).update();

        Response list = api().send("GET", "/api/v1/staff/assignable", admin.token(), null);
        assertThat(list.status()).isEqualTo(200);
        assertThat(list.body())
            .contains(admin.email())
            .contains(manager.email())
            .contains(caretaker.email())
            .doesNotContain(accountant.email())
            .doesNotContain(disabled.email());

        assertThat(api().send("GET", "/api/v1/staff/assignable", manager.token(), null).status()).isEqualTo(200);

        assertThat(api().send("GET", "/api/v1/staff/assignable", null, null).status()).isEqualTo(403);
        assertThat(api().send("GET", "/api/v1/staff/assignable", caretaker.token(), null).status()).isEqualTo(403);
        assertThat(api().send("GET", "/api/v1/staff/assignable", accountant.token(), null).status()).isEqualTo(403);
        assertThat(api().send("GET", "/api/v1/staff/assignable", tenantWithInvoice("10000").token(), null).status())
            .isEqualTo(403);
    }

    @Test
    void theDetailShowsTheDescriptionAndWhereTheComplaintIs() {
        Staff manager = staff(Role.PROPERTY_MANAGER);
        TenantFixture tenant = tenantWithInvoice("10000");
        String id = fileComplaint(tenant, "Gate-" + shortId());

        Response detail = api().send("GET", "/api/v1/complaints/" + id, manager.token(), null);
        assertThat(detail.status()).isEqualTo(200);
        assertThat(detail.body()).contains(DESCRIPTION).contains("\"unitNumber\":\"U1\"");
        assertThat(detail.field("propertyName")).startsWith("Test Plaza ");

        Response missing = api().send("GET", "/api/v1/complaints/" + UUID.randomUUID(), manager.token(), null);
        assertThat(missing.status()).isEqualTo(400);
        assertThat(missing.body()).contains("Complaint not found");
    }

    private String fileComplaint(TenantFixture tenant, String title) {
        Response created = api().send("POST", "/api/v1/me/complaints", tenant.token(),
            "{\"category\":\"SECURITY\",\"title\":\"" + title + "\",\"description\":\"" + DESCRIPTION + "\"}");
        assertThat(created.status()).isEqualTo(201);
        return created.field("id");
    }

    private Response assign(Staff by, String complaintId, Staff to) {
        return api().send("PATCH", "/api/v1/complaints/" + complaintId + "/assign", by.token(),
            "{\"staffUserId\":\"" + to.id() + "\"}");
    }
}
