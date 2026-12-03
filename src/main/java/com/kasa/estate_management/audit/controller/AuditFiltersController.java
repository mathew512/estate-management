package com.kasa.estate_management.audit.controller;

import com.kasa.estate_management.audit.model.AuditAction;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.util.Arrays;
import java.util.List;

@RestController
@RequestMapping("/api/v1/audit")
public class AuditFiltersController {

    public record Filters(List<String> actions, List<String> entityTypes) {}

    private final JdbcClient jdbc;

    public AuditFiltersController(DataSource dataSource) {
        this.jdbc = JdbcClient.create(dataSource);
    }

    /** What the audit screen can filter by: every known action, and the record types present in the log. */
    @GetMapping("/filters")
    public Filters filters() {
        List<String> actions = Arrays.stream(AuditAction.values()).map(Enum::name).toList();
        List<String> types = jdbc.sql("SELECT DISTINCT entity_type FROM audit_log ORDER BY entity_type")
            .query(String.class)
            .list();
        return new Filters(actions, types);
    }
}
