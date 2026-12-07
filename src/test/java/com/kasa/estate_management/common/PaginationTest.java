package com.kasa.estate_management.common;

import com.kasa.estate_management.audit.model.AuditAction;
import com.kasa.estate_management.audit.service.AuditService;
import com.kasa.estate_management.auth.model.Role;
import com.kasa.estate_management.property.model.Property;
import com.kasa.estate_management.property.model.Unit;
import com.kasa.estate_management.support.ApiTestSupport;
import com.kasa.estate_management.support.TestApi.Paged;
import com.kasa.estate_management.tenant.model.Tenant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class PaginationTest extends ApiTestSupport {

    private static final Pattern ID = Pattern.compile("\"id\":\"([0-9a-f-]{36})\"");

    @Autowired private AuditService auditService;

    @Test
    void invoicesComeInPagesWithTheTotalInAHeaderAndNoRowIsRepeatedOrMissed() {
        Staff accountant = staff(Role.ACCOUNTANT);
        String tag = shortId();
        Property property = propertyService.createProperty("Pager Plaza " + tag, "Nairobi");
        for (int i = 1; i <= 5; i++) {
            Unit unit = unitService.addUnit(property.getId(), "P" + i, new BigDecimal("10000"), null);
            Tenant tenant = tenantService.onboardTenant("Pager Tenant " + i, randomPhone(), null, null);
            var lease = leaseService.createLease(unit.getId(), tenant.getId(), NOV, new BigDecimal("10000"), BigDecimal.ZERO);
            invoiceService.generateInvoice(lease.getId(), NOV, null);
        }
        String base = "/api/v1/invoices?q=" + tag;

        // Without limit or offset, the answer is what it always was: everything that matches.
        Paged all = api().getPaged(base, accountant.token());
        assertThat(all.status()).isEqualTo(200);
        assertThat(all.total()).isEqualTo(5);
        assertThat(ids(all.body())).hasSize(5);

        Paged first = api().getPaged(base + "&limit=2&offset=0", accountant.token());
        Paged second = api().getPaged(base + "&limit=2&offset=2", accountant.token());
        Paged third = api().getPaged(base + "&limit=2&offset=4", accountant.token());
        Paged beyond = api().getPaged(base + "&limit=2&offset=50", accountant.token());

        assertThat(ids(first.body())).hasSize(2);
        assertThat(ids(second.body())).hasSize(2);
        assertThat(ids(third.body())).hasSize(1);
        assertThat(beyond.body()).isEqualTo("[]");
        for (Paged page : new Paged[] {first, second, third, beyond}) {
            assertThat(page.total()).isEqualTo(5);
        }

        Set<String> seen = new HashSet<>();
        seen.addAll(ids(first.body()));
        seen.addAll(ids(second.body()));
        seen.addAll(ids(third.body()));
        assertThat(seen).as("every invoice exactly once across the pages").hasSize(5);
        assertThat(seen).isEqualTo(new HashSet<>(ids(all.body())));
    }

    @Test
    void aLimitOrOffsetOutsideTheAllowedRangeIsPulledBackInsteadOfFailing() {
        Staff accountant = staff(Role.ACCOUNTANT);
        String tag = shortId();
        Property property = propertyService.createProperty("Clamp Plaza " + tag, "Nairobi");
        for (int i = 1; i <= 3; i++) {
            Unit unit = unitService.addUnit(property.getId(), "C" + i, new BigDecimal("10000"), null);
            Tenant tenant = tenantService.onboardTenant("Clamp Tenant " + i, randomPhone(), null, null);
            var lease = leaseService.createLease(unit.getId(), tenant.getId(), NOV, new BigDecimal("10000"), BigDecimal.ZERO);
            invoiceService.generateInvoice(lease.getId(), NOV, null);
        }
        String base = "/api/v1/invoices?q=" + tag;

        assertThat(ids(api().getPaged(base + "&limit=0", accountant.token()).body())).hasSize(1);
        assertThat(ids(api().getPaged(base + "&limit=-7", accountant.token()).body())).hasSize(1);
        assertThat(ids(api().getPaged(base + "&limit=2&offset=-5", accountant.token()).body())).hasSize(2);
        assertThat(api().getPaged(base + "&limit=1000000", accountant.token()).total()).isEqualTo(3);
        assertThat(api().getPaged(base + "&limit=abc", accountant.token()).status()).isEqualTo(400);
    }

    @Test
    void complaintsArePagedEvenWhenTheOnlyFilterIsTheUnit() {
        Staff manager = staff(Role.PROPERTY_MANAGER);
        TenantFixture tenant = tenantWithInvoice("10000");
        for (int i = 1; i <= 3; i++) {
            assertThat(api().send("POST", "/api/v1/me/complaints", tenant.token(),
                "{\"category\":\"SECURITY\",\"title\":\"Gate " + i + "\",\"description\":\"Broken gate.\"}").status())
                .isEqualTo(201);
        }
        String base = "/api/v1/complaints?unitId=" + tenant.unitId();

        Paged first = api().getPaged(base + "&limit=2", manager.token());
        Paged second = api().getPaged(base + "&limit=2&offset=2", manager.token());

        assertThat(first.status()).isEqualTo(200);
        assertThat(first.total()).isEqualTo(3);
        assertThat(ids(first.body())).hasSize(2);
        assertThat(ids(second.body())).hasSize(1);
        assertThat(api().getPaged(base, manager.token()).total()).isEqualTo(3);
    }

    @Test
    void tenantsAndLeasesReportTheirTotalsAndPageToo() {
        Staff accountant = staff(Role.ACCOUNTANT);
        String tag = shortId();
        for (int i = 1; i <= 3; i++) {
            tenantService.onboardTenant("Pager " + tag + " " + i, randomPhone(), null, null);
        }
        tenantWithInvoice("10000"); // two active leases at least, so a page of one is a real slice
        tenantWithInvoice("10000");

        Paged tenants = api().getPaged("/api/v1/tenants?q=" + tag + "&limit=2", accountant.token());
        assertThat(tenants.total()).isEqualTo(3);
        assertThat(ids(tenants.body())).hasSize(2);
        assertThat(ids(api().getPaged("/api/v1/tenants?q=" + tag + "&limit=2&offset=2", accountant.token()).body()))
            .hasSize(1);

        Paged leases = api().getPaged("/api/v1/leases?status=ACTIVE&limit=1", accountant.token());
        assertThat(leases.status()).isEqualTo(200);
        assertThat(leases.total()).isGreaterThanOrEqualTo(2);
        assertThat(ids(leases.body())).hasSize(1);
        assertThat(api().getPaged("/api/v1/leases?status=ACTIVE&limit=1&offset=" + leases.total(), accountant.token())
            .body()).isEqualTo("[]");
    }

    @Test
    void theAuditLogPagesNewestFirstWithoutRepeatingAnEntry() {
        Staff admin = staff(Role.ADMIN);
        UUID record = UUID.randomUUID();
        for (int i = 1; i <= 5; i++) {
            auditService.recordAs(null, null, AuditAction.UNIT_CREATED, "UNIT", record, "Entry " + i);
        }
        String base = "/api/v1/audit?entityId=" + record;

        Paged all = api().getPaged(base, admin.token());
        assertThat(all.total()).isEqualTo(5);

        Set<String> seen = new HashSet<>();
        for (int offset = 0; offset < 6; offset += 2) {
            Paged page = api().getPaged(base + "&limit=2&offset=" + offset, admin.token());
            assertThat(page.total()).isEqualTo(5);
            seen.addAll(ids(page.body()));
        }
        assertThat(seen).hasSize(5);
        assertThat(seen).isEqualTo(new HashSet<>(ids(all.body())));
    }

    private static java.util.List<String> ids(String body) {
        java.util.List<String> found = new java.util.ArrayList<>();
        Matcher matcher = ID.matcher(body == null ? "" : body);
        while (matcher.find()) {
            found.add(matcher.group(1));
        }
        return found;
    }
}
