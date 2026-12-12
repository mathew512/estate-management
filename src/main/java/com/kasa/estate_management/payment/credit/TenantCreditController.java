package com.kasa.estate_management.payment.credit;

import com.kasa.estate_management.auth.model.User;
import com.kasa.estate_management.tenant.service.TenantService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.Map;

/** A tenant's own credit balance. Under /api/v1/me, which only the tenant role may use. */
@RestController
@RequestMapping("/api/v1/me")
public class TenantCreditController {

    private final CreditService credit;
    private final TenantService tenantService;

    public TenantCreditController(CreditService credit, TenantService tenantService) {
        this.credit = credit;
        this.tenantService = tenantService;
    }

    @GetMapping("/credit")
    public Map<String, BigDecimal> mine(@AuthenticationPrincipal User user) {
        return Map.of("balance", credit.balance(tenantService.getByUserId(user.getId()).getId()));
    }
}
