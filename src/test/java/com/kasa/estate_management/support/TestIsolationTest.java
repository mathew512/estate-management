package com.kasa.estate_management.support;

import com.kasa.estate_management.payment.mpesa.MpesaClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;

class TestIsolationTest extends IntegrationTestBase {

    @Autowired private MpesaClient mpesaClient;

    @Test
    void theTestsNeverTalkToSafaricomWhateverTheTerminalHasExported() {
        assertThat(mpesaClient.isConfigured()).isFalse();
    }
}
