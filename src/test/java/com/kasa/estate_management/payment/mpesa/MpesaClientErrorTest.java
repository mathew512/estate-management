package com.kasa.estate_management.payment.mpesa;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MpesaClientErrorTest {

    @Test
    void theDarajaVersionIsV2UnlessV1IsAskedForAndNothingElseIsAccepted() {
        assertThat(MpesaClient.c2bPath("v2", "registerurl")).isEqualTo("/mpesa/c2b/v2/registerurl");
        assertThat(MpesaClient.c2bPath("v1", "simulate")).isEqualTo("/mpesa/c2b/v1/simulate");
        assertThat(MpesaClient.c2bPath(" V1 ", "registerurl")).isEqualTo("/mpesa/c2b/v1/registerurl");
        assertThat(MpesaClient.c2bPath("v9", "registerurl")).isEqualTo("/mpesa/c2b/v2/registerurl");
        assertThat(MpesaClient.c2bPath(null, "simulate")).isEqualTo("/mpesa/c2b/v2/simulate");
    }

    @Test
    void theServiceUnreachableErrorIsExplainedInPlainWords() {
        String message = MpesaClient.explain(500,
            "{ \"requestId\":\"x\", \"errorCode\": \"500.003.1001\", \"errorMessage\": \"Service is currently unreachable.\" }");

        assertThat(message).contains("500.003.1001").contains("Safaricom's own message").contains("C2B product");
    }

    @Test
    void badKeysAndOtherErrorsAreToldApart() {
        assertThat(MpesaClient.explain(401, "")).contains("refused the keys");
        assertThat(MpesaClient.explain(400, "{\"errorMessage\":\"Invalid Access Token\"}")).contains("refused the keys");
        assertThat(MpesaClient.explain(404, "Not found")).contains("HTTP 404").contains("Not found");
        assertThat(MpesaClient.explain(500, null)).contains("HTTP 500");
    }
}
