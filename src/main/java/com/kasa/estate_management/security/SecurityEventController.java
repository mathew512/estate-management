package com.kasa.estate_management.security;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Administrator-only: the security rules end with "everything else is admin only", which covers this path. */
@RestController
@RequestMapping("/api/v1/security-events")
public class SecurityEventController {

    private final SecurityEventService events;

    public SecurityEventController(SecurityEventService events) {
        this.events = events;
    }

    /** Newest first. Optional ?kind=LOGIN_FAILED|LOGIN_BLOCKED; limit defaults to 100 and is capped at 500. */
    @GetMapping
    public List<SecurityEventItem> list(@RequestParam(name = "kind", required = false) String kind,
                                        @RequestParam(name = "limit", required = false, defaultValue = "100") int limit) {
        return events.recent(kind, limit);
    }
}
