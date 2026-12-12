package com.kasa.estate_management.payment.c2b;

import com.kasa.estate_management.audit.model.AuditAction;
import com.kasa.estate_management.audit.service.AuditService;
import com.kasa.estate_management.auth.model.User;
import com.kasa.estate_management.common.Paging;
import com.kasa.estate_management.payment.c2b.C2bDtos.C2bAssignRequest;
import com.kasa.estate_management.payment.c2b.C2bDtos.C2bItem;
import com.kasa.estate_management.payment.c2b.C2bDtos.C2bResolveRequest;
import com.kasa.estate_management.payment.c2b.C2bDtos.SimulateRequest;
import com.kasa.estate_management.payment.c2b.C2bService.C2bStatus;
import com.kasa.estate_management.payment.dto.LedgerDtos.CandidateInvoice;
import com.kasa.estate_management.payment.mpesa.MpesaClient;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Under /api/v1/payments/**: administrators and accountants. Registering and simulating are administrators only. */
@RestController
@RequestMapping("/api/v1/payments/c2b")
public class C2bAdminController {

    private final C2bService c2b;
    private final MpesaClient mpesa;
    private final AuditService audit;
    private final String secret;
    private final String shortcode;
    private final String publicBaseUrl;
    private final String paybillNumber;
    private final String tillNumber;

    public C2bAdminController(C2bService c2b, MpesaClient mpesa, AuditService audit,
                              @Value("${mpesa.callback-secret:}") String secret,
                              @Value("${mpesa.c2b-shortcode:}") String shortcode,
                              @Value("${mpesa.public-base-url:}") String publicBaseUrl,
                              @Value("${mpesa.paybill-number:}") String paybillNumber,
                              @Value("${mpesa.till-number:}") String tillNumber) {
        this.c2b = c2b;
        this.mpesa = mpesa;
        this.audit = audit;
        this.secret = secret.trim();
        this.shortcode = shortcode.trim();
        this.publicBaseUrl = publicBaseUrl.trim().replaceAll("/+$", "");
        this.paybillNumber = paybillNumber.trim();
        this.tillNumber = tillNumber.trim();
    }

    /** What is set up, so the screen can say what is missing. */
    @GetMapping("/setup")
    public Map<String, Object> setup() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("mpesaConfigured", mpesa.isConfigured());
        out.put("sandbox", mpesa.isSandbox());
        out.put("shortcodeSet", !shortcode.isEmpty());
        out.put("publicAddressSet", !publicBaseUrl.isEmpty());
        out.put("secretSet", !secret.isEmpty());
        out.put("paybillNumber", paybillNumber);
        out.put("tillNumber", tillNumber);
        return out;
    }

    /** Optional ?status=, ?attention=true (waiting for staff), ?q=, then ?limit= and ?offset=. Total in X-Total-Count. */
    @GetMapping
    public ResponseEntity<List<C2bItem>> list(
        @RequestParam(name = "status", required = false) C2bStatus status,
        @RequestParam(name = "attention", required = false, defaultValue = "false") boolean attention,
        @RequestParam(name = "q", required = false) String q,
        @RequestParam(name = "limit", required = false) Integer limit,
        @RequestParam(name = "offset", required = false) Integer offset
    ) {
        return c2b.search(status, attention, q, Paging.of(limit, offset, 100, 300)).toResponse();
    }

    @GetMapping("/attention-count")
    public Map<String, Long> attentionCount() {
        return Map.of("count", c2b.attentionCount());
    }

    @GetMapping("/open-invoices")
    public List<CandidateInvoice> openInvoices(@RequestParam("tenantId") UUID tenantId) {
        return c2b.openInvoicesOf(tenantId);
    }

    @PostMapping("/{id}/assign")
    public C2bItem assign(@PathVariable("id") UUID id, @Valid @RequestBody C2bAssignRequest request,
                          @AuthenticationPrincipal User actor) {
        return c2b.assign(actor, id, request.invoiceId(), request.note());
    }

    @PostMapping("/{id}/resolve")
    public C2bItem resolve(@PathVariable("id") UUID id, @Valid @RequestBody C2bResolveRequest request,
                           @AuthenticationPrincipal User actor) {
        return c2b.resolveOutsideTheSystem(actor, id, request.note());
    }

    /** Tells Safaricom where to send confirmations. Needs the public address, the secret and the shortcode set. */
    @PostMapping("/register-urls")
    public Map<String, String> registerUrls() {
        if (publicBaseUrl.isEmpty() || secret.isEmpty() || shortcode.isEmpty()) {
            throw new IllegalStateException(
                "Paybill payments are not set up: set MPESA_PUBLIC_BASE_URL, MPESA_CALLBACK_SECRET and MPESA_C2B_SHORTCODE");
        }
        String base = publicBaseUrl + "/api/v1/c2b/" + secret;
        String result = mpesa.registerC2bUrls(shortcode, base + "/confirmation", base + "/validation");
        audit.record(AuditAction.C2B_URLS_REGISTERED, "C2B_TRANSACTION", null,
            "Registered the Paybill/Till confirmation addresses with Safaricom for shortcode " + shortcode);
        return Map.of("message", result);
    }

    /** Sandbox only: asks Safaricom's test system to send us a payment. */
    @PostMapping("/simulate")
    public Map<String, String> simulate(@Valid @RequestBody SimulateRequest request) {
        if (shortcode.isEmpty()) {
            throw new IllegalStateException("Set MPESA_C2B_SHORTCODE first");
        }
        boolean till = "TILL".equalsIgnoreCase(request.kind());
        if (!till && !"PAYBILL".equalsIgnoreCase(request.kind())) {
            throw new IllegalArgumentException("Choose PAYBILL or TILL");
        }
        String phone = (request.phone() == null || request.phone().isBlank()) ? "254708374149" : request.phone();
        String result = mpesa.simulateC2b(shortcode, till, request.amount(), phone, till ? "" : request.account());
        return Map.of("message", result);
    }
}
