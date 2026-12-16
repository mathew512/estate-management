package com.kasa.estate_management.publicsite;

import com.kasa.estate_management.publicsite.PublicDtos.EnquiryKind;
import com.kasa.estate_management.publicsite.PublicDtos.EnquiryRequest;
import com.kasa.estate_management.publicsite.PublicDtos.PublicUnit;
import com.kasa.estate_management.security.RateLimitService;
import com.kasa.estate_management.siteaccount.SiteAuthException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Endpoints for the public website. Anyone can call these, so they expose and accept as little as possible. */
@RestController
@RequestMapping("/api/v1/public")
public class PublicController {

    private static final Map<String, String> ACCEPTED =
        Map.of("message", "Thank you. We have received your message and will contact you shortly.");

    private final PublicService publicService;
    private final RateLimitService rateLimitService;

    public PublicController(PublicService publicService, RateLimitService rateLimitService) {
        this.publicService = publicService;
        this.rateLimitService = rateLimitService;
    }

    @GetMapping("/vacant-units")
    public List<PublicUnit> vacantUnits() {
        return publicService.vacantUnits();
    }

    /** A photo of a vacant, listed unit. Anything else is simply "not found". size=thumb is the small version. */
    @GetMapping("/photos/{id}")
    public ResponseEntity<byte[]> photo(@PathVariable("id") UUID id,
                                        @RequestParam(name = "size", required = false, defaultValue = "full") String size) {
        return publicService.photo(id, "thumb".equals(size))
            .map(bytes -> ResponseEntity.ok()
                .contentType(MediaType.IMAGE_JPEG)
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePublic())
                .body(bytes))
            .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Messages from people who are not signed in: landlords and general questions. Enquiring about renting a home
     * needs a website account, so those go to /api/v1/site/enquiries instead.
     */
    @PostMapping("/enquiries")
    public ResponseEntity<Map<String, String>> enquire(@Valid @RequestBody EnquiryRequest request,
                                                       HttpServletRequest httpRequest) {
        rateLimitService.checkEnquiry(httpRequest.getRemoteAddr());

        // A real visitor never sees the hidden field. A bot that filled it in is told it worked, and ignored.
        if (request.website() != null && !request.website().isBlank()) {
            return ResponseEntity.accepted().body(ACCEPTED);
        }
        if (request.kind() == EnquiryKind.RENT) {
            throw new SiteAuthException("Please create an account or sign in to enquire about a home.");
        }

        publicService.submitEnquiry(request, null);
        return ResponseEntity.accepted().body(ACCEPTED);
    }
}
