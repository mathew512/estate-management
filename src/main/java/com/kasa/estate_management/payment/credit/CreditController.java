package com.kasa.estate_management.payment.credit;

import com.kasa.estate_management.auth.model.User;
import com.kasa.estate_management.payment.credit.CreditDtos.CreditHistory;
import com.kasa.estate_management.payment.credit.CreditDtos.CreditHolder;
import com.kasa.estate_management.payment.credit.CreditDtos.CreditState;
import com.kasa.estate_management.payment.credit.CreditDtos.HoldRequest;
import com.kasa.estate_management.payment.credit.CreditDtos.RefundRequest;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Under /api/v1/payments/**, which the security rules already limit to administrators and accountants. */
@RestController
@RequestMapping("/api/v1/payments/credit")
public class CreditController {

    private final CreditService credit;

    public CreditController(CreditService credit) {
        this.credit = credit;
    }

    @GetMapping
    public List<CreditHolder> holders() {
        return credit.holders();
    }

    @GetMapping("/tenants/{id}")
    public CreditHistory history(@PathVariable("id") UUID id) {
        return credit.history(id);
    }

    @PostMapping("/tenants/{id}/apply")
    public CreditState apply(@PathVariable("id") UUID id) {
        return credit.applyNow(id);
    }

    @PostMapping("/tenants/{id}/refund")
    public CreditState refund(@PathVariable("id") UUID id, @Valid @RequestBody RefundRequest request,
                              @AuthenticationPrincipal User actor) {
        return credit.refund(actor.getId(), id, request.amount(), request.note());
    }

    /** Holds the unapplied part of a Paybill payment as credit. */
    @PostMapping("/c2b/{id}")
    public CreditState holdFromPaybill(@PathVariable("id") UUID id, @Valid @RequestBody HoldRequest request,
                                       @AuthenticationPrincipal User actor) {
        return credit.holdFromC2b(actor.getId(), id, request.tenantId(), request.note());
    }
}
