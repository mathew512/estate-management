package com.kasa.estate_management.publicsite;

import com.kasa.estate_management.auth.model.User;
import com.kasa.estate_management.publicsite.EnquiryDtos.EnquiryItem;
import com.kasa.estate_management.publicsite.EnquiryDtos.EnquiryStatus;
import com.kasa.estate_management.publicsite.EnquiryDtos.UpdateEnquiryRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Who may call what is decided in SecurityConfig: managers read and answer, only administrators delete. */
@RestController
@RequestMapping("/api/v1/enquiries")
public class EnquiryController {

    private final EnquiryService enquiries;

    public EnquiryController(EnquiryService enquiries) {
        this.enquiries = enquiries;
    }

    /** Optional ?status=NEW|CONTACTED|CLOSED and ?q= (part of a name, phone, email or message). */
    @GetMapping
    public List<EnquiryItem> list(@RequestParam(name = "status", required = false) EnquiryStatus status,
                                  @RequestParam(name = "q", required = false) String q) {
        return enquiries.search(status, q);
    }

    @GetMapping("/new-count")
    public Map<String, Long> newCount() {
        return Map.of("count", enquiries.newCount());
    }

    @GetMapping("/{id}")
    public EnquiryItem get(@PathVariable("id") UUID id) {
        return enquiries.get(id);
    }

    @PatchMapping("/{id}")
    public EnquiryItem update(@PathVariable("id") UUID id,
                              @Valid @RequestBody UpdateEnquiryRequest request,
                              @AuthenticationPrincipal User actor) {
        return enquiries.update(actor, id, request.status(), request.note());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable("id") UUID id) {
        enquiries.delete(id);
        return ResponseEntity.noContent().build();
    }
}
