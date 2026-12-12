package com.kasa.estate_management.payment.deposit;

import com.kasa.estate_management.auth.model.User;
import com.kasa.estate_management.common.Paging;
import com.kasa.estate_management.payment.deposit.DepositDtos.ApplyRequest;
import com.kasa.estate_management.payment.deposit.DepositDtos.DeductRequest;
import com.kasa.estate_management.payment.deposit.DepositDtos.DepositListItem;
import com.kasa.estate_management.payment.deposit.DepositDtos.DepositState;
import com.kasa.estate_management.payment.deposit.DepositDtos.DepositStatement;
import com.kasa.estate_management.payment.deposit.DepositDtos.ReceiveRequest;
import com.kasa.estate_management.payment.deposit.DepositDtos.RefundRequest;
import com.kasa.estate_management.payment.deposit.DepositService.DepositView;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Under /api/v1/payments/**, which the security rules already limit to administrators and accountants. */
@RestController
@RequestMapping("/api/v1/payments/deposits")
public class DepositController {

    private final DepositService deposits;

    public DepositController(DepositService deposits) {
        this.deposits = deposits;
    }

    /** ?view=ALL|TO_REFUND|MISSING, ?q=, then ?limit= and ?offset=. The total is in X-Total-Count. */
    @GetMapping
    public ResponseEntity<List<DepositListItem>> list(
        @RequestParam(name = "view", required = false, defaultValue = "ALL") DepositView view,
        @RequestParam(name = "q", required = false) String q,
        @RequestParam(name = "limit", required = false) Integer limit,
        @RequestParam(name = "offset", required = false) Integer offset
    ) {
        return deposits.search(view, q, Paging.of(limit, offset, 100, 300)).toResponse();
    }

    @GetMapping("/attention-count")
    public Map<String, Long> attentionCount() {
        return Map.of("count", deposits.toSettleCount());
    }

    @GetMapping("/{leaseId}")
    public DepositStatement statement(@PathVariable("leaseId") UUID leaseId) {
        return deposits.statement(leaseId, null);
    }

    @PostMapping("/{leaseId}/receive")
    public DepositState receive(@PathVariable("leaseId") UUID leaseId, @Valid @RequestBody ReceiveRequest request,
                                @AuthenticationPrincipal User actor) {
        return deposits.receive(actor.getId(), leaseId, request.amount(), request.note());
    }

    @PostMapping("/{leaseId}/deduct")
    public DepositState deduct(@PathVariable("leaseId") UUID leaseId, @Valid @RequestBody DeductRequest request,
                               @AuthenticationPrincipal User actor) {
        return deposits.deduct(actor.getId(), leaseId, request.amount(), request.category(), request.note());
    }

    @PostMapping("/{leaseId}/apply")
    public DepositState apply(@PathVariable("leaseId") UUID leaseId, @Valid @RequestBody ApplyRequest request,
                              @AuthenticationPrincipal User actor) {
        return deposits.applyToInvoices(actor.getId(), leaseId, request.amount());
    }

    @PostMapping("/{leaseId}/refund")
    public DepositState refund(@PathVariable("leaseId") UUID leaseId, @Valid @RequestBody RefundRequest request,
                               @AuthenticationPrincipal User actor) {
        return deposits.refund(actor.getId(), leaseId, request.amount(), request.note());
    }
}
