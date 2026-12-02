package com.kasa.estate_management.billing.service;

import com.kasa.estate_management.billing.dto.BillingDtos.MeterReadingResponse;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class MeterReadingQueryService {

    private static final int LIMIT = 24;

    private final JdbcClient jdbc;

    public MeterReadingQueryService(DataSource dataSource) {
        this.jdbc = JdbcClient.create(dataSource);
    }

    /** The most recent readings for one unit, newest first. */
    @Transactional(readOnly = true)
    public List<MeterReadingResponse> recent(UUID unitId) {
        return jdbc.sql("""
                SELECT id, unit_id, reading_date, previous_reading, current_reading,
                       rate_per_unit, total_charge, created_at
                FROM meter_readings
                WHERE unit_id = :unitId
                ORDER BY reading_date DESC, created_at DESC
                LIMIT :limit""")
            .param("unitId", unitId)
            .param("limit", LIMIT)
            .query((rs, rowNum) -> new MeterReadingResponse(
                rs.getObject("id", UUID.class),
                rs.getObject("unit_id", UUID.class),
                rs.getObject("reading_date", LocalDate.class),
                rs.getBigDecimal("previous_reading"),
                rs.getBigDecimal("current_reading"),
                rs.getBigDecimal("rate_per_unit"),
                rs.getBigDecimal("total_charge"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant()))
            .list();
    }
}
