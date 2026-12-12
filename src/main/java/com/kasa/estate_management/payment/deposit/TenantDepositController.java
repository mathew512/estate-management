package com.kasa.estate_management.payment.deposit;

import com.kasa.estate_management.auth.model.User;
import com.kasa.estate_management.payment.deposit.DepositDtos.DepositListItem;
import com.kasa.estate_management.payment.deposit.DepositDtos.DepositStatement;
import com.kasa.estate_management.tenant.service.TenantService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** A tenant's own deposits. Under /api/v1/me, which only the tenant role may use. */
@RestController
@RequestMapping("/api/v1/me/deposits")
public class TenantDepositController {

    private final DepositService deposits;
    private final TenantService tenantService;

    public TenantDepositController(DepositService deposits, TenantService tenantService) {
        this.deposits = deposits;
        this.tenantService = tenantService;
    }

    @GetMapping
    public List<DepositListItem> mine(@AuthenticationPrincipal User user) {
        return deposits.forTenant(tenantService.getByUserId(user.getId()).getId());
    }

    @GetMapping("/{leaseId}")
    public DepositStatement statement(@PathVariable("leaseId") UUID leaseId, @AuthenticationPrincipal User user) {
        return deposits.statement(leaseId, tenantService.getByUserId(user.getId()).getId());
    }
}
