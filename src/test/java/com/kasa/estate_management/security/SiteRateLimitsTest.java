package com.kasa.estate_management.security;

import com.kasa.estate_management.common.TooManyRequestsException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SiteRateLimitsTest {

    @Test
    void creatingAccountsIsLimitedPerAddress() {
        SiteRateLimits limits = new SiteRateLimits(15, 2, 100, 100);

        limits.beforeRegister("1.1.1.1");
        limits.beforeRegister("1.1.1.1");
        assertThatThrownBy(() -> limits.beforeRegister("1.1.1.1")).isInstanceOf(TooManyRequestsException.class);

        limits.beforeRegister("2.2.2.2"); // another address is not affected
    }

    @Test
    void signingInIsLimitedPerEmailAndASuccessfulSignInStartsTheCountAgain() {
        SiteRateLimits limits = new SiteRateLimits(15, 100, 100, 2);

        limits.beforeLogin("3.3.3.3", "a@example.com");
        limits.beforeLogin("3.3.3.3", "A@Example.com");
        limits.afterLoginSuccess("3.3.3.3", "a@example.com");

        limits.beforeLogin("3.3.3.3", "a@example.com");
        limits.beforeLogin("3.3.3.3", "a@example.com");
        assertThatThrownBy(() -> limits.beforeLogin("3.3.3.3", "a@example.com"))
            .isInstanceOf(TooManyRequestsException.class);
    }
}
