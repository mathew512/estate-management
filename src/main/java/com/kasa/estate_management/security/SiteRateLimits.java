package com.kasa.estate_management.security;

import com.kasa.estate_management.common.TooManyRequestsException;
import com.kasa.estate_management.security.SlidingWindowLimiter.Decision;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

/** Limits for the website's visitor accounts: creating accounts, signing in and asking for reset codes. */
@Component
public class SiteRateLimits {

    private static final int MAX_KEYS = 10_000;

    private final SlidingWindowLimiter registerByIp;
    private final SlidingWindowLimiter loginByIp;
    private final SlidingWindowLimiter loginByEmail;
    private final SlidingWindowLimiter resetByIp;

    public SiteRateLimits(
        @Value("${ratelimit.site.window-minutes:15}") int windowMinutes,
        @Value("${ratelimit.site.register-per-ip:5}") int registerPerIp,
        @Value("${ratelimit.site.login-per-ip:20}") int loginPerIp,
        @Value("${ratelimit.site.login-per-email:5}") int loginPerEmail
    ) {
        Duration window = Duration.ofMinutes(Math.max(1, windowMinutes));
        this.registerByIp = new SlidingWindowLimiter(registerPerIp, Duration.ofHours(1), MAX_KEYS);
        this.loginByIp = new SlidingWindowLimiter(loginPerIp, window, MAX_KEYS);
        this.loginByEmail = new SlidingWindowLimiter(loginPerEmail, window, MAX_KEYS);
        // Each account is also held to three codes an hour by the reset service itself.
        this.resetByIp = new SlidingWindowLimiter(60, Duration.ofHours(1), MAX_KEYS);
    }

    public void beforeRegister(String ip) {
        Decision decision = registerByIp.tryAcquire(ipKey(ip), Instant.now());
        if (!decision.allowed()) {
            throw new TooManyRequestsException(decision.retryAfterSeconds());
        }
    }

    public void beforeLogin(String ip, String email) {
        Instant now = Instant.now();
        String ipKey = ipKey(ip);

        Decision byIp = loginByIp.tryAcquire(ipKey, now);
        if (!byIp.allowed()) {
            throw new TooManyRequestsException(byIp.retryAfterSeconds());
        }
        Decision byEmail = loginByEmail.tryAcquire(normalize(email), now);
        if (!byEmail.allowed()) {
            loginByIp.releaseLast(ipKey); // a refused request must not use up the address's allowance
            throw new TooManyRequestsException(byEmail.retryAfterSeconds());
        }
    }

    public void afterLoginSuccess(String ip, String email) {
        loginByIp.releaseLast(ipKey(ip));
        loginByEmail.clear(normalize(email));
    }

    /** Asking for a reset code, or trying one. */
    public void beforeReset(String ip) {
        Decision decision = resetByIp.tryAcquire(ipKey(ip), Instant.now());
        if (!decision.allowed()) {
            throw new TooManyRequestsException(decision.retryAfterSeconds());
        }
    }

    @Scheduled(fixedDelay = 300_000)
    public void cleanup() {
        Instant now = Instant.now();
        registerByIp.cleanup(now);
        loginByIp.cleanup(now);
        loginByEmail.cleanup(now);
        resetByIp.cleanup(now);
    }

    private static String ipKey(String ip) {
        return (ip == null || ip.isBlank()) ? "unknown" : ip;
    }

    private static String normalize(String email) {
        String value = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        return value.length() > 254 ? value.substring(0, 254) : value;
    }
}
