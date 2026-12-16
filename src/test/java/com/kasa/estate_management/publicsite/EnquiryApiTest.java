package com.kasa.estate_management.publicsite;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.property.model.Property;
import com.kasa.estate_management.property.model.Unit;
import com.kasa.estate_management.support.ApiTestSupport;
import com.kasa.estate_management.support.TestApi.Response;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class EnquiryApiTest extends ApiTestSupport {

    private static final Pattern COUNT = Pattern.compile("\"count\":(\\d+)");

    @Test
    void managersSeeEnquiriesWithTheHomeTheyAskedAboutAndCanFilterAndSearch() {
        Staff manager = staff(Role.PROPERTY_MANAGER);
        Property property = propertyService.createProperty("Enquiry Plaza " + shortId(), "Kilimani");
        Unit unit = unitService.addUnit(property.getId(), "E1", new BigDecimal("15000"), null);
        assertThat(api().send("PATCH", "/api/v1/properties/" + property.getId() + "/listing",
            manager.token(), "{\"publicListing\":true}").status()).isEqualTo(200);

        String name = "Seeker" + shortId();
        assertThat(enquire(name, unit.getId()).status()).isEqualTo(202);

        Response found = api().send("GET", "/api/v1/enquiries?q=" + name, manager.token(), null);
        assertThat(found.status()).isEqualTo(200);
        assertThat(found.body())
            .contains(name)
            .contains("\"status\":\"NEW\"")
            .contains("\"kind\":\"MANAGEMENT\"")
            .contains("\"unitLabel\":\"" + property.getName() + " / E1\"")
            .contains("\"handledBy\":null");

        assertThat(api().send("GET", "/api/v1/enquiries?status=NEW&q=" + name, manager.token(), null).body())
            .contains(name);
        assertThat(api().send("GET", "/api/v1/enquiries?status=CLOSED&q=" + name, manager.token(), null).body())
            .doesNotContain(name);
        assertThat(api().send("GET", "/api/v1/enquiries?status=banana", manager.token(), null).status())
            .isEqualTo(400);
    }

    @Test
    void anEnquiryMovesThroughItsStatusesWithANoteAndEveryChangeIsAuditedWithoutPersonalDetails() {
        Staff manager = staff(Role.PROPERTY_MANAGER);
        String name = "Mover" + shortId();
        enquire(name, null);
        String id = idOf(name, manager);
        long before = newCount(manager);

        Response contacted = api().send("PATCH", "/api/v1/enquiries/" + id, manager.token(),
            "{\"status\":\"CONTACTED\",\"note\":\"Called, viewing on Friday.\"}");
        assertThat(contacted.status()).isEqualTo(200);
        assertThat(contacted.body())
            .contains("\"status\":\"CONTACTED\"")
            .contains("Called, viewing on Friday.")
            .contains("\"handledBy\":\"Test PROPERTY_MANAGER\"");
        assertThat(newCount(manager)).isEqualTo(before - 1);

        assertThat(api().send("PATCH", "/api/v1/enquiries/" + id, manager.token(),
            "{\"status\":\"CLOSED\",\"note\":null}").body()).contains("\"status\":\"CLOSED\"").contains("\"note\":null");
        assertThat(api().send("GET", "/api/v1/enquiries?status=CLOSED&q=" + name, manager.token(), null).body())
            .contains(name);

        // reopening is allowed
        assertThat(api().send("PATCH", "/api/v1/enquiries/" + id, manager.token(), "{\"status\":\"NEW\"}").status())
            .isEqualTo(200);
        assertThat(newCount(manager)).isEqualTo(before);

        long entries = jdbc()
            .sql("SELECT count(*) FROM audit_log WHERE entity_id = :id AND action = 'ENQUIRY_UPDATED'")
            .param("id", id)
            .query(Long.class)
            .single();
        assertThat(entries).isEqualTo(3);

        String leaked = jdbc()
            .sql("SELECT string_agg(summary, ' ') FROM audit_log WHERE entity_id = :id")
            .param("id", id)
            .query(String.class)
            .single();
        assertThat(leaked).doesNotContain(name).doesNotContain("0712345678").doesNotContain("still available");
    }

    @Test
    void onlyManagersReadAndAnswerAndOnlyAdministratorsDelete() {
        Staff manager = staff(Role.PROPERTY_MANAGER);
        Staff admin = staff(Role.ADMIN);
        String name = "Guarded" + shortId();
        enquire(name, null);
        String id = idOf(name, manager);
        String one = "/api/v1/enquiries/" + id;

        String[] outsiders = {null, staff(Role.ACCOUNTANT).token(), staff(Role.CARETAKER).token(),
            tenantWithInvoice("10000").token()};
        for (String token : outsiders) {
            assertThat(api().send("GET", "/api/v1/enquiries", token, null).status()).isEqualTo(403);
            assertThat(api().send("GET", "/api/v1/enquiries/new-count", token, null).status()).isEqualTo(403);
            assertThat(api().send("GET", one, token, null).status()).isEqualTo(403);
            assertThat(api().send("PATCH", one, token, "{\"status\":\"CLOSED\"}").status()).isEqualTo(403);
            assertThat(api().send("DELETE", one, token, null).status()).isEqualTo(403);
        }

        assertThat(api().send("DELETE", one, manager.token(), null).status()).isEqualTo(403);
        assertThat(api().send("GET", one, manager.token(), null).status()).isEqualTo(200);

        assertThat(api().send("DELETE", one, admin.token(), null).status()).isEqualTo(204);
        Response gone = api().send("GET", one, admin.token(), null);
        assertThat(gone.status()).isEqualTo(400);
        assertThat(gone.body()).contains("Enquiry not found");

        long entries = jdbc()
            .sql("SELECT count(*) FROM audit_log WHERE entity_id = :id AND action = 'ENQUIRY_DELETED'")
            .param("id", id)
            .query(Long.class)
            .single();
        assertThat(entries).isEqualTo(1);
    }

    @Test
    void badUpdatesAreRefused() {
        Staff manager = staff(Role.PROPERTY_MANAGER);
        String name = "Strict" + shortId();
        enquire(name, null);
        String path = "/api/v1/enquiries/" + idOf(name, manager);

        assertThat(api().send("PATCH", path, manager.token(), "{\"status\":\"BANANA\"}").status()).isEqualTo(400);
        assertThat(api().send("PATCH", path, manager.token(), "{}").status()).isEqualTo(400);
        assertThat(api().send("PATCH", path, manager.token(),
            "{\"status\":\"CLOSED\",\"note\":\"" + "x".repeat(1001) + "\"}").status()).isEqualTo(400);

        Response unknown = api().send("PATCH", "/api/v1/enquiries/" + UUID.randomUUID(), manager.token(),
            "{\"status\":\"CLOSED\"}");
        assertThat(unknown.status()).isEqualTo(400);
        assertThat(unknown.body()).contains("Enquiry not found");

        // nothing above changed it
        assertThat(api().send("GET", path, manager.token(), null).body()).contains("\"status\":\"NEW\"");
    }

    private Response enquire(String name, UUID unitId) {
        String unit = unitId == null ? "" : ",\"unitId\":\"" + unitId + "\"";
        return api().send("POST", "/api/v1/public/enquiries", null,
            "{\"kind\":\"MANAGEMENT\",\"fullName\":\"" + name + "\",\"phoneNumber\":\"0712345678\","
                + "\"message\":\"Is it still available?\",\"consent\":true,\"website\":\"\"" + unit + "}");
    }

    private String idOf(String name, Staff manager) {
        Response list = api().send("GET", "/api/v1/enquiries?q=" + name, manager.token(), null);
        assertThat(list.status()).isEqualTo(200);
        return list.field("id");
    }

    private long newCount(Staff manager) {
        Matcher matcher = COUNT.matcher(api().send("GET", "/api/v1/enquiries/new-count", manager.token(), null).body());
        assertThat(matcher.find()).isTrue();
        return Long.parseLong(matcher.group(1));
    }
}
