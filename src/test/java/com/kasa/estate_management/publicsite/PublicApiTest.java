package com.kasa.estate_management.publicsite;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.property.model.Property;
import com.kasa.estate_management.property.model.Unit;
import com.kasa.estate_management.property.model.UnitStatus;
import com.kasa.estate_management.support.ApiTestSupport;
import com.kasa.estate_management.support.TestApi.Response;
import com.kasa.estate_management.tenant.model.Tenant;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PublicApiTest extends ApiTestSupport {

    private static final String MESSAGE = "I would like to view a two bedroom.";

    @Test
    void nothingIsPublicUntilAManagerSwitchesTheListingOnAndOnlyVacantUnitsAreShown() {
        Staff admin = staff(Role.ADMIN);
        Property property = propertyService.createProperty("Listing Plaza " + shortId(), "Kilimani");
        Unit vacant = unitService.addUnit(property.getId(), "L1", new BigDecimal("18000"), "WM-SECRET-1");
        Unit maintenance = unitService.addUnit(property.getId(), "L2", new BigDecimal("19000"), null);
        unitService.updateStatus(maintenance.getId(), UnitStatus.MAINTENANCE);
        Unit occupied = unitService.addUnit(property.getId(), "L3", new BigDecimal("20000"), null);
        Tenant tenant = tenantService.onboardTenant("Hidden Tenant", randomPhone(), null, null);
        leaseService.createLease(occupied.getId(), tenant.getId(), NOV, new BigDecimal("20000"), BigDecimal.ZERO);

        assertThat(publicUnits().body()).doesNotContain(vacant.getId().toString());

        assertThat(setListing(admin, property.getId(), true).status()).isEqualTo(200);

        Response listed = publicUnits();
        assertThat(listed.status()).isEqualTo(200);
        assertThat(listed.body())
            .contains(vacant.getId().toString())
            .contains(property.getName())
            .contains("Kilimani")
            .contains("\"unitNumber\":\"L1\"")
            .contains("\"monthlyRent\":18000")
            .doesNotContain(maintenance.getId().toString())
            .doesNotContain(occupied.getId().toString())
            .doesNotContain("Hidden Tenant")
            .doesNotContain("WM-SECRET-1")
            .doesNotContain("waterMeter");

        assertThat(setListing(admin, property.getId(), false).status()).isEqualTo(200);
        assertThat(publicUnits().body()).doesNotContain(vacant.getId().toString());

        long entries = jdbc()
            .sql("SELECT count(*) FROM audit_log WHERE entity_id = :id AND action = 'PROPERTY_LISTING_CHANGED'")
            .param("id", property.getId().toString())
            .query(Long.class)
            .single();
        assertThat(entries).isEqualTo(2);
    }

    @Test
    void onlyManagersCanSwitchTheListing() {
        Property property = propertyService.createProperty("Switch Plaza " + shortId(), "Westlands");
        String path = "/api/v1/properties/" + property.getId() + "/listing";
        String on = "{\"publicListing\":true}";

        assertThat(api().send("PATCH", path, null, on).status()).isEqualTo(403);
        assertThat(api().send("PATCH", path, staff(Role.ACCOUNTANT).token(), on).status()).isEqualTo(403);
        assertThat(api().send("PATCH", path, staff(Role.CARETAKER).token(), on).status()).isEqualTo(403);
        assertThat(api().send("PATCH", path, tenantWithInvoice("10000").token(), on).status()).isEqualTo(403);

        assertThat(api().send("PATCH", path, staff(Role.PROPERTY_MANAGER).token(), on).status()).isEqualTo(200);

        Response missing = api().send("PATCH", path, staff(Role.ADMIN).token(), "{}");
        assertThat(missing.status()).isEqualTo(400);
        assertThat(missing.body()).contains("publicListing is required");
    }

    @Test
    void anEnquiryIsStoredWithoutLoggingInAndTheTeamIsNotified() {
        String name = "Enquirer " + shortId();

        Response response = api().send("POST", "/api/v1/public/enquiries", null,
            json("MANAGEMENT", name, "0712345678", "visitor@example.com", MESSAGE, null, "true", ""));

        assertThat(response.status()).isEqualTo(202);
        assertThat(response.body()).contains("Thank you");
        assertThat(count("SELECT count(*) FROM enquiries WHERE full_name = :n AND message = :m AND status = 'NEW'",
            name, MESSAGE)).isEqualTo(1);

        long emails = jdbc()
            .sql("SELECT count(*) FROM notifications WHERE recipient = 'enquiries@example.com' AND body LIKE :p")
            .param("p", "%" + name + "%")
            .query(Long.class)
            .single();
        assertThat(emails).isEqualTo(1);
    }

    @Test
    void aUnitIsAttachedToAnEnquiryOnlyWhenItIsPublicAndVacant() {
        Staff admin = staff(Role.ADMIN);
        Property property = propertyService.createProperty("Attach Plaza " + shortId(), "Lavington");
        Unit unit = unitService.addUnit(property.getId(), "A1", new BigDecimal("15000"), null);

        String first = "Hidden " + shortId();
        enquire(first, unit.getId());
        assertThat(count("SELECT count(*) FROM enquiries WHERE full_name = :n AND unit_id IS NULL", first, null))
            .isEqualTo(1);

        assertThat(setListing(admin, property.getId(), true).status()).isEqualTo(200);

        String second = "Public " + shortId();
        enquire(second, unit.getId());
        long attached = jdbc()
            .sql("SELECT count(*) FROM enquiries WHERE full_name = :n AND unit_id = :u")
            .param("n", second)
            .param("u", unit.getId())
            .query(Long.class)
            .single();
        assertThat(attached).isEqualTo(1);
    }

    @Test
    void anEnquiryThatFillsTheHiddenFieldIsAcceptedButNotStored() {
        String name = "Robot " + shortId();

        Response response = api().send("POST", "/api/v1/public/enquiries", null,
            json("MANAGEMENT", name, "0712345678", null, MESSAGE, null, "true", "http://spam.example"));

        assertThat(response.status()).isEqualTo(202);
        assertThat(count("SELECT count(*) FROM enquiries WHERE full_name = :n", name, null)).isZero();
    }

    @Test
    void badEnquiriesAreRefusedAndNothingIsStored() {
        String name = "Refused " + shortId();
        String longMessage = "x".repeat(2001);

        String[] bodies = {
            json("MANAGEMENT", name, "0712345678", null, MESSAGE, null, null, ""),        // no consent
            json("MANAGEMENT", name, "0712345678", null, MESSAGE, null, "false", ""),     // consent refused
            json("MANAGEMENT", name, "abc", null, MESSAGE, null, "true", ""),             // not a phone number
            json("MANAGEMENT", name, "0712345678", "not-an-email", MESSAGE, null, "true", ""),
            json("MANAGEMENT", name, "0712345678", null, "", null, "true", ""),           // empty message
            json("MANAGEMENT", name, "0712345678", null, longMessage, null, "true", ""),  // too long
            json(null, name, "0712345678", null, MESSAGE, null, "true", ""),        // no type
            json("BANANA", name, "0712345678", null, MESSAGE, null, "true", ""),    // unknown type
        };

        for (int i = 0; i < bodies.length; i++) {
            Response response = api().send("POST", "/api/v1/public/enquiries", null, bodies[i]);
            assertThat(response.status()).as("bad enquiry #" + i).isEqualTo(400);
        }
        assertThat(count("SELECT count(*) FROM enquiries WHERE full_name = :n", name, null)).isZero();
    }

    private void enquire(String name, UUID unitId) {
        Response response = api().send("POST", "/api/v1/public/enquiries", null,
            json("MANAGEMENT", name, "0712345678", null, MESSAGE, unitId, "true", ""));
        assertThat(response.status()).isEqualTo(202);
    }

    private Response publicUnits() {
        return api().send("GET", "/api/v1/public/vacant-units", null, null);
    }

    private Response setListing(Staff by, UUID propertyId, boolean on) {
        return api().send("PATCH", "/api/v1/properties/" + propertyId + "/listing", by.token(),
            "{\"publicListing\":" + on + "}");
    }

    private long count(String sql, String name, String message) {
        var query = jdbc().sql(sql).param("n", name);
        if (message != null) {
            query = query.param("m", message);
        }
        return query.query(Long.class).single();
    }

    private static String json(String kind, String name, String phone, String email, String message,
                               UUID unit, String consent, String website) {
        StringBuilder sb = new StringBuilder("{");
        if (kind != null) sb.append("\"kind\":\"").append(kind).append("\",");
        sb.append("\"fullName\":\"").append(name).append("\",");
        sb.append("\"phoneNumber\":\"").append(phone).append("\",");
        if (email != null) sb.append("\"email\":\"").append(email).append("\",");
        sb.append("\"message\":\"").append(message).append("\",");
        if (unit != null) sb.append("\"unitId\":\"").append(unit).append("\",");
        if (consent != null) sb.append("\"consent\":").append(consent).append(",");
        sb.append("\"website\":\"").append(website == null ? "" : website).append("\"}");
        return sb.toString();
    }
}
