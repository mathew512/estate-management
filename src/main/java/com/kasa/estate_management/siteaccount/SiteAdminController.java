package com.kasa.estate_management.siteaccount;

import com.kasa.estate_management.common.Paging;
import com.kasa.estate_management.siteaccount.SiteDtos.AccountListItem;
import com.kasa.estate_management.siteaccount.SiteDtos.AdminPasswordRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Administrators only: the security rules end with "everything else is admin only", which covers this path. */
@RestController
@RequestMapping("/api/v1/site-accounts")
public class SiteAdminController {

    private final SiteAdminService admin;

    public SiteAdminController(SiteAdminService admin) {
        this.admin = admin;
    }

    /** Optional ?q= (name, email or phone), ?limit= and ?offset=. The total is in X-Total-Count. */
    @GetMapping
    public ResponseEntity<List<AccountListItem>> list(
        @RequestParam(name = "q", required = false) String q,
        @RequestParam(name = "limit", required = false) Integer limit,
        @RequestParam(name = "offset", required = false) Integer offset
    ) {
        return admin.search(q, Paging.of(limit, offset, 50, 200)).toResponse();
    }

    @PostMapping("/{id}/password")
    public ResponseEntity<Void> setPassword(@PathVariable("id") UUID id,
                                            @Valid @RequestBody AdminPasswordRequest request) {
        admin.resetPassword(id, request.newPassword());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable("id") UUID id) {
        admin.delete(id);
        return ResponseEntity.noContent().build();
    }
}
