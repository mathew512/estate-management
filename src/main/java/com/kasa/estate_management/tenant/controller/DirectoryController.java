package com.kasa.estate_management.tenant.controller;

import com.kasa.estate_management.common.Paging;
import com.kasa.estate_management.tenant.dto.DirectoryDtos.LeaseListItem;
import com.kasa.estate_management.tenant.dto.DirectoryDtos.TenantListItem;
import com.kasa.estate_management.tenant.model.LeaseStatus;
import com.kasa.estate_management.tenant.service.TenantLeaseQueryService;
import org.springframework.http.ResponseEntity;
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

    /** Optional ?q= (part of a name or phone number), ?limit= and ?offset=. The total is in X-Total-Count. */
    @GetMapping("/tenants")
    public ResponseEntity<List<TenantListItem>> tenants(
        @RequestParam(name = "q", required = false) String q,
        @RequestParam(name = "limit", required = false) Integer limit,
        @RequestParam(name = "offset", required = false) Integer offset
    ) {
        return queries.tenants(q, Paging.of(limit, offset, 200, 200)).toResponse();
    }

    /** Optional ?status=ACTIVE|ENDED|TERMINATED, ?limit= and ?offset=. The total is in X-Total-Count. */
    @GetMapping("/leases")
    public ResponseEntity<List<LeaseListItem>> leases(
        @RequestParam(name = "status", required = false) LeaseStatus status,
        @RequestParam(name = "limit", required = false) Integer limit,
        @RequestParam(name = "offset", required = false) Integer offset
    ) {
        return queries.leases(status, Paging.of(limit, offset, 300, 300)).toResponse();
    }
}
