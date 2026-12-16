package com.kasa.estate_management.siteaccount;

import com.kasa.estate_management.publicsite.PublicDtos.EnquiryRequest;
import com.kasa.estate_management.publicsite.PublicService;
import com.kasa.estate_management.security.RateLimitService;
import com.kasa.estate_management.security.SiteRateLimits;
import com.kasa.estate_management.siteaccount.SiteAccountService.Account;
import com.kasa.estate_management.siteaccount.SiteAccountService.Session;
import com.kasa.estate_management.siteaccount.SiteDtos.AccountResponse;
import com.kasa.estate_management.siteaccount.SiteDtos.DeleteRequest;
import com.kasa.estate_management.siteaccount.SiteDtos.LoginRequest;
import com.kasa.estate_management.siteaccount.SiteDtos.RegisterRequest;
import com.kasa.estate_management.siteaccount.SiteDtos.SessionResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * The website's visitor accounts. These addresses are public on purpose: a visitor signs in with their own token
 * in the X-Site-Token header. That token is useless everywhere else, and staff tokens are useless here.
 */
@RestController
@RequestMapping("/api/v1/site")
public class SiteController {

    private static final String HEADER = "X-Site-Token";
    private static final Map<String, String> ACCEPTED =
        Map.of("message", "Thank you. We have received your message and will contact you shortly.");

    private final SiteAccountService accounts;
    private final SiteRateLimits limits;
    private final RateLimitService rateLimitService;
    private final PublicService publicService;

    public SiteController(SiteAccountService accounts, SiteRateLimits limits,
                          RateLimitService rateLimitService, PublicService publicService) {
        this.accounts = accounts;
        this.limits = limits;
        this.rateLimitService = rateLimitService;
        this.publicService = publicService;
    }

    @PostMapping("/register")
    public ResponseEntity<SessionResponse> register(@Valid @RequestBody RegisterRequest request,
                                                    HttpServletRequest http) {
        limits.beforeRegister(http.getRemoteAddr());
        Session session = accounts.register(request.fullName(), request.email(), request.phoneNumber(), request.password());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(session));
    }

    @PostMapping("/login")
    public SessionResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        String ip = http.getRemoteAddr();
        limits.beforeLogin(ip, request.email());
        Session session = accounts.login(request.email(), request.password());
        limits.afterLoginSuccess(ip, request.email());
        return toResponse(session);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@RequestHeader(name = HEADER, required = false) String token) {
        accounts.logout(token);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public AccountResponse me(@RequestHeader(name = HEADER, required = false) String token) {
        return toResponse(require(token));
    }

    /** An enquiry from a signed-in visitor. Looking for a home must come through here. */
    @PostMapping("/enquiries")
    public ResponseEntity<Map<String, String>> enquire(@RequestHeader(name = HEADER, required = false) String token,
                                                       @Valid @RequestBody EnquiryRequest request,
                                                       HttpServletRequest http) {
        Account account = require(token);
        rateLimitService.checkEnquiry(http.getRemoteAddr());

        if (request.website() != null && !request.website().isBlank()) {
            return ResponseEntity.accepted().body(ACCEPTED); // the hidden field was filled in: a bot
        }
        publicService.submitEnquiry(request, account.id());
        return ResponseEntity.accepted().body(ACCEPTED);
    }

    @PostMapping("/delete-account")
    public ResponseEntity<Void> deleteAccount(@RequestHeader(name = HEADER, required = false) String token,
                                              @Valid @RequestBody DeleteRequest request) {
        Account account = require(token);
        accounts.deleteAccount(account.id(), request.password());
        return ResponseEntity.noContent().build();
    }

    private Account require(String token) {
        return accounts.authenticate(token)
            .orElseThrow(() -> new SiteAuthException("Please sign in again."));
    }

    private static AccountResponse toResponse(Account a) {
        return new AccountResponse(a.id(), a.fullName(), a.email(), a.phoneNumber());
    }

    private static SessionResponse toResponse(Session s) {
        return new SessionResponse(s.token(), toResponse(s.account()));
    }
}
