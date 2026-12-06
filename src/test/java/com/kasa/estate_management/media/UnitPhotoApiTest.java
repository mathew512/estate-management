package com.kasa.estate_management.media;

import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.property.model.Property;
import com.kasa.estate_management.property.model.Unit;
import com.kasa.estate_management.support.ApiTestSupport;
import com.kasa.estate_management.support.TestApi.BinaryResponse;
import com.kasa.estate_management.support.TestApi.Response;
import com.kasa.estate_management.support.TestImages;
import com.kasa.estate_management.tenant.model.Tenant;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class UnitPhotoApiTest extends ApiTestSupport {

    private record Fixture(Property property, Unit unit) {}

    @Test
    void aManagerCanUploadViewAndDeleteAPhoto() {
        Staff manager = staff(Role.PROPERTY_MANAGER);
        Fixture f = newUnit();
        String base = "/api/v1/units/" + f.unit().getId() + "/photos";

        Response created = upload(manager, f, TestImages.jpeg(2400, 1600), "photo.jpg", "image/jpeg");
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.body()).contains("\"width\":1600").contains("\"cover\":true");
        String id = created.field("id");

        assertThat(api().send("GET", base, manager.token(), null).body()).contains(id);

        BinaryResponse full = api().getBytes(base + "/" + id + "/image", manager.token());
        BinaryResponse thumb = api().getBytes(base + "/" + id + "/image?size=thumb", manager.token());
        assertThat(full.status()).isEqualTo(200);
        assertThat(full.contentType()).isEqualTo("image/jpeg");
        assertThat(full.body()[0] & 0xFF).isEqualTo(0xFF);
        assertThat(full.body()[1] & 0xFF).isEqualTo(0xD8);
        assertThat(thumb.body().length).isLessThan(full.body().length);

        assertThat(api().send("DELETE", base + "/" + id, manager.token(), null).status()).isEqualTo(204);
        assertThat(api().send("GET", base, manager.token(), null).body()).isEqualTo("[]");
        assertThat(api().getBytes(base + "/" + id + "/image", manager.token()).status()).isEqualTo(404);

        assertThat(auditCount(f.unit().getId(), "UNIT_PHOTO_ADDED")).isEqualTo(1);
        assertThat(auditCount(f.unit().getId(), "UNIT_PHOTO_REMOVED")).isEqualTo(1);
    }

    @Test
    void onlyManagersChangePhotosButAllStaffCanLookAtThem() {
        Staff manager = staff(Role.PROPERTY_MANAGER);
        Fixture f = newUnit();
        String id = upload(manager, f, TestImages.jpeg(800, 600), "a.jpg", "image/jpeg").field("id");
        String base = "/api/v1/units/" + f.unit().getId() + "/photos";
        TenantFixture tenant = tenantWithInvoice("10000");

        String[] outsiders = {null, staff(Role.ACCOUNTANT).token(), staff(Role.CARETAKER).token(), tenant.token()};
        for (String token : outsiders) {
            assertThat(api().upload(base, token, "x.jpg", "image/jpeg", TestImages.jpeg(800, 600)).status()).isEqualTo(403);
            assertThat(api().send("DELETE", base + "/" + id, token, null).status()).isEqualTo(403);
            assertThat(api().send("PATCH", base + "/" + id + "/cover", token, null).status()).isEqualTo(403);
        }

        assertThat(api().send("GET", base, staff(Role.CARETAKER).token(), null).status()).isEqualTo(200);
        assertThat(api().send("GET", base, staff(Role.ACCOUNTANT).token(), null).status()).isEqualTo(200);
        assertThat(api().send("GET", base, null, null).status()).isEqualTo(403);
        assertThat(api().send("GET", base, tenant.token(), null).status()).isEqualTo(403);
        assertThat(api().getBytes(base + "/" + id + "/image", staff(Role.CARETAKER).token()).status()).isEqualTo(200);
        assertThat(api().getBytes(base + "/" + id + "/image", null).status()).isEqualTo(403);
    }

    @Test
    void aUnitHoldsEightPhotosAndTheCoverCanBeChanged() {
        Staff manager = staff(Role.PROPERTY_MANAGER);
        Fixture f = newUnit();
        String base = "/api/v1/units/" + f.unit().getId() + "/photos";

        String first = upload(manager, f, TestImages.jpeg(500, 400), "1.jpg", "image/jpeg").field("id");
        String second = upload(manager, f, TestImages.jpeg(500, 400), "2.jpg", "image/jpeg").field("id");
        for (int i = 2; i < 8; i++) {
            assertThat(upload(manager, f, TestImages.jpeg(500, 400), i + ".jpg", "image/jpeg").status()).isEqualTo(201);
        }

        Response ninth = upload(manager, f, TestImages.jpeg(500, 400), "9.jpg", "image/jpeg");
        assertThat(ninth.status()).isEqualTo(400);
        assertThat(ninth.body()).contains("at most 8");

        assertThat(api().send("GET", base, manager.token(), null).body().indexOf(first))
            .isLessThan(api().send("GET", base, manager.token(), null).body().indexOf(second));

        Response changed = api().send("PATCH", base + "/" + second + "/cover", manager.token(), null);
        assertThat(changed.status()).isEqualTo(200);
        assertThat(changed.body().indexOf(second)).isLessThan(changed.body().indexOf(first));
        assertThat(changed.body()).contains("\"cover\":true");
        assertThat(auditCount(f.unit().getId(), "UNIT_PHOTO_COVER_CHANGED")).isEqualTo(1);

        assertThat(api().send("PATCH", base + "/" + UUID.randomUUID() + "/cover", manager.token(), null).status())
            .isEqualTo(400);
    }

    @Test
    void visitorsSeeAPhotoOnlyWhileItsUnitIsVacantAndItsPropertyIsListed() {
        Staff manager = staff(Role.PROPERTY_MANAGER);
        Fixture f = newUnit();
        String id = upload(manager, f, TestImages.jpeg(1200, 800), "a.jpg", "image/jpeg").field("id");
        String path = "/api/v1/public/photos/" + id;

        assertThat(api().getBytes(path, null).status()).isEqualTo(404); // property not listed yet

        assertThat(api().send("PATCH", "/api/v1/properties/" + f.property().getId() + "/listing",
            manager.token(), "{\"publicListing\":true}").status()).isEqualTo(200);

        BinaryResponse visible = api().getBytes(path, null);
        assertThat(visible.status()).isEqualTo(200);
        assertThat(visible.contentType()).isEqualTo("image/jpeg");
        assertThat(visible.cacheControl()).contains("max-age=3600");
        assertThat(api().getBytes(path + "?size=thumb", null).body().length).isLessThan(visible.body().length);
        assertThat(api().send("GET", "/api/v1/public/vacant-units", null, null).body())
            .contains("\"photoIds\":[\"" + id + "\"]");
        assertThat(api().getBytes("/api/v1/public/photos/" + UUID.randomUUID(), null).status()).isEqualTo(404);

        Tenant tenant = tenantService.onboardTenant("Photo Tenant", randomPhone(), null, null);
        leaseService.createLease(f.unit().getId(), tenant.getId(), NOV, new BigDecimal("20000"), BigDecimal.ZERO);

        assertThat(api().getBytes(path, null).status()).isEqualTo(404); // now occupied
        assertThat(api().send("GET", "/api/v1/public/vacant-units", null, null).body()).doesNotContain(id);
    }

    @Test
    void badUploadsAreRefusedAndTheFileTypeIsDecidedByItsContent() {
        Staff manager = staff(Role.PROPERTY_MANAGER);
        Fixture f = newUnit();
        byte[] svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>"
            .getBytes(StandardCharsets.UTF_8);

        Response disguised = upload(manager, f, svg, "photo.jpg", "image/jpeg");
        assertThat(disguised.status()).isEqualTo(400);
        assertThat(disguised.body()).contains("JPEG or PNG");

        assertThat(upload(manager, f, new byte[0], "empty.jpg", "image/jpeg").status()).isEqualTo(400);
        assertThat(upload(manager, f, "just words".getBytes(StandardCharsets.UTF_8), "a.txt", "text/plain").status())
            .isEqualTo(400);

        // a genuine PNG is accepted even though it is named and labelled as something else
        Response png = upload(manager, f, TestImages.png(600, 400), "notes.txt", "text/plain");
        assertThat(png.status()).isEqualTo(201);

        Response unknown = api().upload("/api/v1/units/" + UUID.randomUUID() + "/photos", manager.token(),
            "a.jpg", "image/jpeg", TestImages.jpeg(800, 600));
        assertThat(unknown.status()).isEqualTo(400);
        assertThat(unknown.body()).contains("Unit not found");

        Response noFile = api().send("POST", "/api/v1/units/" + f.unit().getId() + "/photos", manager.token(), "{}");
        assertThat(noFile.status()).isEqualTo(415);
    }

    @Test
    void unitDetailsAreSavedCheckedAndShownToVisitors() {
        Staff manager = staff(Role.PROPERTY_MANAGER);
        Fixture f = newUnit();
        String path = "/api/v1/units/" + f.unit().getId() + "/details";
        String listing = "/api/v1/properties/" + f.property().getId() + "/listing";

        Response saved = api().send("PATCH", path, manager.token(),
            "{\"bedrooms\":2,\"bathrooms\":1,\"description\":\"Sunny corner unit near the park.\"}");
        assertThat(saved.status()).isEqualTo(200);
        assertThat(saved.body()).contains("\"bedrooms\":2").contains("\"photoCount\":0");

        assertThat(api().send("GET", "/api/v1/properties/" + f.property().getId() + "/unit-media",
            staff(Role.CARETAKER).token(), null).body()).contains("Sunny corner unit");

        assertThat(api().send("PATCH", listing, manager.token(), "{\"publicListing\":true}").status()).isEqualTo(200);
        assertThat(api().send("GET", "/api/v1/public/vacant-units", null, null).body())
            .contains("\"bedrooms\":2").contains("\"bathrooms\":1").contains("Sunny corner unit");

        assertThat(api().send("PATCH", path, manager.token(), "{\"bedrooms\":99}").status()).isEqualTo(400);
        assertThat(api().send("PATCH", path, manager.token(), "{\"bathrooms\":-1}").status()).isEqualTo(400);
        assertThat(api().send("PATCH", path, manager.token(),
            "{\"description\":\"" + "x".repeat(1001) + "\"}").status()).isEqualTo(400);
        assertThat(api().send("PATCH", path, staff(Role.ACCOUNTANT).token(), "{}").status()).isEqualTo(403);
        assertThat(api().send("PATCH", "/api/v1/units/" + UUID.randomUUID() + "/details", manager.token(), "{}")
            .status()).isEqualTo(400);

        assertThat(api().send("PATCH", path, manager.token(), "{}").status()).isEqualTo(200);
        assertThat(api().send("GET", "/api/v1/public/vacant-units", null, null).body())
            .doesNotContain("Sunny corner unit");
    }

    private Fixture newUnit() {
        Property property = propertyService.createProperty("Photo Plaza " + shortId(), "Kileleshwa");
        Unit unit = unitService.addUnit(property.getId(), "P1", new BigDecimal("20000"), null);
        return new Fixture(property, unit);
    }

    private Response upload(Staff by, Fixture f, byte[] data, String name, String type) {
        return api().upload("/api/v1/units/" + f.unit().getId() + "/photos", by.token(), name, type, data);
    }

    private long auditCount(UUID unitId, String action) {
        return jdbc().sql("SELECT count(*) FROM audit_log WHERE entity_id = :id AND action = :action")
            .param("id", unitId.toString())
            .param("action", action)
            .query(Long.class)
            .single();
    }
}
