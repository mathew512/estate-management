package com.kasa.estate_management.publicsite;

import com.kasa.estate_management.publicsite.PublicDtos.EnquiryRequest;
import com.kasa.estate_management.publicsite.PublicDtos.PublicUnit;
import com.kasa.estate_management.security.RateLimitService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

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

    @PostMapping("/enquiries")
    public ResponseEntity<Map<String, String>> enquire(@Valid @RequestBody EnquiryRequest request,
                                                       HttpServletRequest httpRequest) {
        rateLimitService.checkEnquiry(httpRequest.getRemoteAddr());

        // A real visitor never sees the hidden field. A bot that filled it in is told it worked, and ignored.
        if (request.website() != null && !request.website().isBlank()) {
            return ResponseEntity.accepted().body(ACCEPTED);
        }

        publicService.submitEnquiry(request);
        return ResponseEntity.accepted().body(ACCEPTED);
    }
}
