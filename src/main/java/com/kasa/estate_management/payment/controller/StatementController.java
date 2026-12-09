package com.kasa.estate_management.payment.controller;

import com.kasa.estate_management.payment.dto.StatementDtos.ReceiptResponse;
import com.kasa.estate_management.payment.dto.StatementDtos.StatementResponse;
import com.kasa.estate_management.payment.service.StatementService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Staff side. A statement is under /api/v1/tenants (administrators, managers and accountants, like invoices);
 * a receipt is under /api/v1/payments (administrators and accountants, like the payments page).
 */
@RestController
@RequestMapping("/api/v1")
public class StatementController {

    private final StatementService statements;

    public StatementController(StatementService statements) {
        this.statements = statements;
    }

    @GetMapping("/tenants/{id}/statement")
    public StatementResponse statement(
        @PathVariable("id") UUID id,
        @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        return statements.statement(id, from, to);
    }

    @GetMapping("/payments/ledger/{id}/receipt")
    public ReceiptResponse receipt(@PathVariable("id") UUID id) {
        return statements.receipt(id, null);
    }
}
