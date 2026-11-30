package com.kasa.estate_management.property;

import com.kasa.estate_management.property.model.Property;
import com.kasa.estate_management.property.model.Unit;
import com.kasa.estate_management.property.model.UnitStatus;
import com.kasa.estate_management.support.ApiTestSupport;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UnitStatusRulesTest extends ApiTestSupport {

    @Test
    void aVacantUnitCanGoToMaintenanceAndBack() {
        Unit unit = newUnit();

        assertThat(unitService.updateStatus(unit.getId(), UnitStatus.MAINTENANCE).getStatus())
            .isEqualTo(UnitStatus.MAINTENANCE);
        assertThat(unitService.updateStatus(unit.getId(), UnitStatus.VACANT).getStatus())
            .isEqualTo(UnitStatus.VACANT);
    }

    @Test
    void aUnitCannotBeMarkedOccupiedByHand() {
        Unit unit = newUnit();

        assertThatThrownBy(() -> unitService.updateStatus(unit.getId(), UnitStatus.OCCUPIED))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("lease");
    }

    @Test
    void anOccupiedUnitCannotBeFreedByHandButEndingTheLeaseFreesIt() {
        TenantFixture occupied = tenantWithInvoice("10000");

        assertThatThrownBy(() -> unitService.updateStatus(occupied.unitId(), UnitStatus.VACANT))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("End the lease");

        leaseService.endLease(occupied.leaseId());

        assertThat(unitService.updateStatus(occupied.unitId(), UnitStatus.MAINTENANCE).getStatus())
            .isEqualTo(UnitStatus.MAINTENANCE);
    }

    private Unit newUnit() {
        Property property = propertyService.createProperty("Rules Plaza " + UUID.randomUUID(), "Nairobi");
        return unitService.addUnit(property.getId(), "U1", new BigDecimal("9000"), null);
    }
}
