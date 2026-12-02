package com.kasa.estate_management.tenant.controller;

import com.kasa.estate_management.tenant.dto.DirectoryDtos.LeaseListItem;
import com.kasa.estate_management.tenant.dto.DirectoryDtos.TenantListItem;
import com.kasa.estate_management.tenant.model.LeaseStatus;
import com.kasa.estate_management.tenant.service.TenantLeaseQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class DirectoryController {

    private final TenantLeaseQueryService queries;

    public DirectoryController(TenantLeaseQueryService queries) {
        this.queries = queries;
    }

    /** Optional ?q= matches part of a name or phone number. */
    @GetMapping("/tenants")
    public List<TenantListItem> tenants(@RequestParam(name = "q", required = false) String q) {
        return queries.tenants(q);
    }

    /** Optional ?status=ACTIVE|ENDED|TERMINATED. */
    @GetMapping("/leases")
    public List<LeaseListItem> leases(@RequestParam(name = "status", required = false) LeaseStatus status) {
        return queries.leases(status);
    }
}
