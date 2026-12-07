package com.kasa.estate_management.publicsite;

import com.kasa.estate_management.security.SecurityEventService;
import com.kasa.estate_management.common.TooManyRequestsException;
import com.kasa.estate_management.security.RateLimitService;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class EnquiryRateLimitTest {

    @Test
    void oneAddressIsLimitedWhileAnotherIsNot() {
        RateLimitService limits = new RateLimitService(mock(SecurityEventService.class), 15, 20, 5, 10, 60, 3, 100);

        for (int i = 0; i < 3; i++) {
            limits.checkEnquiry("1.1.1.1");
        }
        assertThatThrownBy(() -> limits.checkEnquiry("1.1.1.1")).isInstanceOf(TooManyRequestsException.class);

        limits.checkEnquiry("2.2.2.2");
    }

    @Test
    void aTotalCapStopsEveryoneWhenSomethingIsFloodingFromManyAddresses() {
        RateLimitService limits = new RateLimitService(mock(SecurityEventService.class), 15, 20, 5, 10, 60, 100, 4);

        for (int i = 0; i < 4; i++) {
            limits.checkEnquiry("10.0.0." + i);
        }
        assertThatThrownBy(() -> limits.checkEnquiry("10.0.0.99")).isInstanceOf(TooManyRequestsException.class);
    }
}
