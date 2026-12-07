package com.kasa.estate_management.publicsite;

import com.kasa.estate_management.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EnquiryRetentionTest extends ApiTestSupport {

    @Autowired private EnquiryService enquiryService;

    @Test
    void closedEnquiriesPastTheRetentionPeriodAreDeletedAndNothingElseIs() {
        String tag = shortId();
        UUID oldClosed = insert("OldClosed" + tag, "CLOSED", 400);
        UUID oldStillOpen = insert("OldOpen" + tag, "NEW", 400);
        UUID oldContacted = insert("OldContacted" + tag, "CONTACTED", 400);
        UUID recentClosed = insert("RecentClosed" + tag, "CLOSED", 10);

        int purged = enquiryService.purgeClosedOlderThan(365);

        assertThat(purged).isGreaterThanOrEqualTo(1);
        assertThat(exists(oldClosed)).isFalse();
        assertThat(exists(oldStillOpen)).isTrue();
        assertThat(exists(oldContacted)).isTrue();
        assertThat(exists(recentClosed)).isTrue();

        long entries = jdbc().sql("SELECT count(*) FROM audit_log WHERE action = 'ENQUIRIES_PURGED'")
            .query(Long.class).single();
        assertThat(entries).isGreaterThanOrEqualTo(1);
    }

    @Test
    void aRetentionPeriodUnderThirtyDaysIsRefusedSoATypoCannotWipeTheTable() {
        assertThatThrownBy(() -> enquiryService.purgeClosedOlderThan(0))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("at least 30");
        assertThatThrownBy(() -> enquiryService.purgeClosedOlderThan(29))
            .isInstanceOf(IllegalArgumentException.class);
    }

    private UUID insert(String name, String status, int daysOld) {
        return jdbc().sql("INSERT INTO enquiries (kind, full_name, phone_number, message, status, created_at, updated_at)"
                + " VALUES ('OTHER', :name, '0712345678', 'retention test', :status,"
                + " now() - (CAST(:days AS integer) * interval '1 day'),"
                + " now() - (CAST(:days AS integer) * interval '1 day'))"
                + " RETURNING id")
            .param("name", name)
            .param("status", status)
            .param("days", daysOld)
            .query((rs, n) -> rs.getObject(1, UUID.class))
            .single();
    }

    private boolean exists(UUID id) {
        return jdbc().sql("SELECT count(*) FROM enquiries WHERE id = :id")
            .param("id", id)
            .query(Long.class)
            .single() > 0;
    }
}
