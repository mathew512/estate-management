package com.kasa.estate_management.billing.controller;

import com.kasa.estate_management.billing.dto.BillingDtos.ApplyPenaltyRequest;
import com.kasa.estate_management.billing.dto.BillingDtos.GenerateInvoiceRequest;
import com.kasa.estate_management.billing.dto.BillingDtos.InvoiceResponse;
import com.kasa.estate_management.billing.dto.InvoiceViews.InvoiceListItem;
import com.kasa.estate_management.billing.model.Invoice;
import com.kasa.estate_management.billing.model.InvoiceStatus;
import com.kasa.estate_management.billing.service.InvoiceQueryService;
import com.kasa.estate_management.billing.service.InvoiceService;
import com.kasa.estate_management.common.Paging;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/invoices")
public class InvoiceController {

    private final InvoiceService invoiceService;
    private final InvoiceQueryService invoiceQueryService;

    public InvoiceController(InvoiceService invoiceService, InvoiceQueryService invoiceQueryService) {
        this.invoiceService = invoiceService;
        this.invoiceQueryService = invoiceQueryService;
    }

    @PostMapping("/generate")
    public ResponseEntity<InvoiceResponse> generate(@Valid @RequestBody GenerateInvoiceRequest request) {
        Invoice invoice = invoiceService.generateInvoice(
            request.leaseId(), request.periodMonth(), request.utilityAmount());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(invoice));
    }

    @PatchMapping("/{id}/penalty")
    public InvoiceResponse applyPenalty(@PathVariable("id") UUID id,
                                        @Valid @RequestBody ApplyPenaltyRequest request) {
        return toResponse(invoiceService.applyPenalty(id, request.penaltyAmount()));
    }

    @GetMapping("/{id}")
    public InvoiceListItem getById(@PathVariable("id") UUID id) {
        return invoiceQueryService.get(id);
    }

    /**
     * All filters are optional: ?status=, ?month=2026-11-01 (any day in the month), ?q= tenant, unit or
     * property, then ?limit= and ?offset=. The total number of matches is in the X-Total-Count header.
     */
    @GetMapping
    public ResponseEntity<List<InvoiceListItem>> list(
        @RequestParam(name = "status", required = false) InvoiceStatus status,
        @RequestParam(name = "month", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate month,
        @RequestParam(name = "q", required = false) String q,
        @RequestParam(name = "limit", required = false) Integer limit,
        @RequestParam(name = "offset", required = false) Integer offset
    ) {
        return invoiceQueryService.search(status, month, q, Paging.of(limit, offset, 300, 300)).toResponse();
    }

    private InvoiceResponse toResponse(Invoice i) {
        return new InvoiceResponse(
            i.getId(), i.getLease().getId(), i.getPeriodMonth(),
            i.getRentAmount(), i.getUtilityAmount(), i.getPenaltyAmount(), i.getTotalAmount(),
            i.getAmountPaid(), i.getStatus(), i.getDueDate(), i.getCreatedAt()
        );
    }
}
