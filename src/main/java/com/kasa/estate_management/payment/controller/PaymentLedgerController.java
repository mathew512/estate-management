package com.kasa.estate_management.payment.controller;

import com.kasa.estate_management.auth.model.User;
import com.kasa.estate_management.common.Paging;
import com.kasa.estate_management.payment.dto.LedgerDtos.CandidateInvoice;
import com.kasa.estate_management.payment.dto.LedgerDtos.PaymentListItem;
import com.kasa.estate_management.payment.dto.LedgerDtos.ReconcileRequest;
import com.kasa.estate_management.payment.dto.LedgerDtos.ResolveRequest;
import com.kasa.estate_management.payment.model.PaymentMethod;
import com.kasa.estate_management.payment.model.PaymentStatus;
import com.kasa.estate_management.payment.service.PaymentQueryService;
import com.kasa.estate_management.payment.service.PaymentService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Under /api/v1/payments/**, which the security rules already limit to administrators and accountants. */
@RestController
@RequestMapping("/api/v1/payments/ledger")
public class PaymentLedgerController {

    private final PaymentQueryService queries;
    private final PaymentService payments;

    public PaymentLedgerController(PaymentQueryService queries, PaymentService payments) {
        this.queries = queries;
        this.payments = payments;
    }

    /**
     * All filters are optional: ?status=, ?method=, ?attention=true, ?q= (tenant, unit, property, reference
     * or receipt), ?from= and ?to= (dates), then ?limit= and ?offset=. The total is in X-Total-Count.
     */
    @GetMapping
    public ResponseEntity<List<PaymentListItem>> list(
        @RequestParam(name = "status", required = false) PaymentStatus status,
        @RequestParam(name = "method", required = false) PaymentMethod method,
        @RequestParam(name = "attention", required = false, defaultValue = "false") boolean attention,
        @RequestParam(name = "q", required = false) String q,
        @RequestParam(name = "from", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(name = "to", required = false)
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(name = "limit", required = false) Integer limit,
        @RequestParam(name = "offset", required = false) Integer offset
    ) {
        return queries.search(status, method, attention, q, from, to, Paging.of(limit, offset, 100, 300))
            .toResponse();
    }

    @GetMapping("/attention-count")
    public Map<String, Long> attentionCount() {
        return Map.of("count", queries.attentionCount());
    }

    @GetMapping("/{id}/candidate-invoices")
    public List<CandidateInvoice> candidates(@PathVariable("id") UUID id) {
        return queries.candidates(id);
    }

    @PostMapping("/{id}/reconcile")
    public PaymentListItem reconcile(@PathVariable("id") UUID id,
                                     @Valid @RequestBody ReconcileRequest request,
                                     @AuthenticationPrincipal User actor) {
        payments.reconcile(actor, id, request.invoiceId(), request.note());
        return queries.get(id);
    }

    @PostMapping("/{id}/resolve")
    public PaymentListItem resolve(@PathVariable("id") UUID id,
                                   @Valid @RequestBody ResolveRequest request,
                                   @AuthenticationPrincipal User actor) {
        payments.resolveWithoutApplying(actor, id, request.note());
        return queries.get(id);
    }
}
