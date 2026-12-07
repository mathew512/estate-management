package com.kasa.estate_management.security;

import com.kasa.estate_management.common.TooManyRequestsException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class RateLimitServiceTest {

    private final SecurityEventService events = mock(SecurityEventService.class);

    @Test
    void aBlockedAccountIsRecordedOnceNotOncePerRefusedRequest() {
        RateLimitService limits = new RateLimitService(events, 15, 100, 2, 10, 60, 5, 100);

        limits.beforeLogin("1.1.1.1", "a@example.com");
        limits.beforeLogin("1.1.1.1", "a@example.com");
        assertThatThrownBy(() -> limits.beforeLogin("1.1.1.1", "a@example.com"))
            .isInstanceOf(TooManyRequestsException.class);
        assertThatThrownBy(() -> limits.beforeLogin("1.1.1.1", "a@example.com"))
            .isInstanceOf(TooManyRequestsException.class);

        verify(events, times(1)).record(eq("LOGIN_BLOCKED"), eq("a@example.com"), eq("1.1.1.1"), anyString());
    }

    @Test
    void aBlockedAddressIsRecordedOnceAndNamesNoAccount() {
        RateLimitService limits = new RateLimitService(events, 15, 2, 100, 10, 60, 5, 100);

        limits.beforeLogin("2.2.2.2", "a@example.com");
        limits.beforeLogin("2.2.2.2", "b@example.com");
        assertThatThrownBy(() -> limits.beforeLogin("2.2.2.2", "c@example.com"))
            .isInstanceOf(TooManyRequestsException.class);
        assertThatThrownBy(() -> limits.beforeLogin("2.2.2.2", "d@example.com"))
            .isInstanceOf(TooManyRequestsException.class);

        verify(events, times(1)).record(eq("LOGIN_BLOCKED"), isNull(), eq("2.2.2.2"), anyString());
    }

    @Test
    void aSuccessfulLoginClearsTheAccountCounterSoNothingIsBlockedOrRecorded() {
        RateLimitService limits = new RateLimitService(events, 15, 100, 2, 10, 60, 5, 100);

        limits.beforeLogin("3.3.3.3", "a@example.com");
        limits.beforeLogin("3.3.3.3", "a@example.com");
        limits.afterLoginSuccess("3.3.3.3", "a@example.com");

        limits.beforeLogin("3.3.3.3", "a@example.com");
        limits.beforeLogin("3.3.3.3", "a@example.com");

        verifyNoInteractions(events);
    }
}
