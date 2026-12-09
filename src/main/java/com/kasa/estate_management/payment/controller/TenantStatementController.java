package com.kasa.estate_management.payment.controller;

import com.kasa.estate_management.auth.model.User;
import com.kasa.estate_management.payment.dto.StatementDtos.ReceiptResponse;
import com.kasa.estate_management.payment.dto.StatementDtos.StatementResponse;
import com.kasa.estate_management.payment.dto.StatementDtos.TenantPaymentItem;
import com.kasa.estate_management.payment.service.StatementService;
import com.kasa.estate_management.tenant.service.TenantService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** A tenant's own statement and receipts. Under /api/v1/me, which only the tenant role may use. */
@RestController
@RequestMapping("/api/v1/me")
public class TenantStatementController {

    private final StatementService statements;
    private final TenantService tenantService;

    public TenantStatementController(StatementService statements, TenantService tenantService) {
        this.statements = statements;
        this.tenantService = tenantService;
    }

    @GetMapping("/statement")
    public StatementResponse statement(
        @AuthenticationPrincipal User user,
        @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        return statements.statement(tenantService.getByUserId(user.getId()).getId(), from, to);
    }

    @GetMapping("/payments")
    public List<TenantPaymentItem> payments(@AuthenticationPrincipal User user) {
        return statements.paymentsOf(tenantService.getByUserId(user.getId()).getId());
    }

    @GetMapping("/payments/{id}/receipt")
    public ReceiptResponse receipt(@PathVariable("id") UUID id, @AuthenticationPrincipal User user) {
        return statements.receipt(id, tenantService.getByUserId(user.getId()).getId());
    }
}
