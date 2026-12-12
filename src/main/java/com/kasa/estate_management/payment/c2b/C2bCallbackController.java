package com.kasa.estate_management.payment.c2b;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

/**
 * The addresses Safaricom calls for Paybill and Till payments. They are public, so the secret in the address is
 * the protection: a wrong or missing secret gets "not found", and nothing is read or stored.
 */
@RestController
@RequestMapping("/api/v1/c2b")
public class C2bCallbackController {

    private static final Logger log = LoggerFactory.getLogger(C2bCallbackController.class);

    private final C2bService c2b;
    private final String secret;

    public C2bCallbackController(C2bService c2b, @Value("${mpesa.callback-secret:}") String secret) {
        this.c2b = c2b;
        this.secret = secret == null ? "" : secret.trim();
    }

    @PostMapping("/{secret}/confirmation")
    public ResponseEntity<Map<String, String>> confirmation(@PathVariable("secret") String given,
                                                            @RequestBody Map<String, Object> body) {
        if (!secretMatches(given)) {
            return ResponseEntity.notFound().build();
        }
        try {
            c2b.accept(body);
        } catch (IllegalArgumentException e) {
            log.warn("Rejected an unusable Paybill/Till confirmation: {}", e.getMessage());
            return ResponseEntity.badRequest().body(Map.of("ResultCode", "1", "ResultDesc", "Unusable message"));
        }
        return ResponseEntity.ok(Map.of("ResultCode", "0", "ResultDesc", "Accepted"));
    }

    @PostMapping("/{secret}/validation")
    public ResponseEntity<Map<String, String>> validation(@PathVariable("secret") String given,
                                                          @RequestBody Map<String, Object> body) {
        if (!secretMatches(given)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(c2b.validate(body));
    }

    private boolean secretMatches(String given) {
        if (secret.isEmpty() || given == null) {
            return false; // with no secret configured, nothing is accepted
        }
        return MessageDigest.isEqual(secret.getBytes(StandardCharsets.UTF_8), given.getBytes(StandardCharsets.UTF_8));
    }
}
