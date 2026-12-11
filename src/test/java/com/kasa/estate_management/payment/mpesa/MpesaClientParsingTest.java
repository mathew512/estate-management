package com.kasa.estate_management.payment.mpesa;

import com.kasa.estate_management.payment.mpesa.MpesaClient.StkQueryResult;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MpesaClientParsingTest {

    @Test
    void aSuccessfulAnswerIsReadAsSuccess() {
        StkQueryResult result = MpesaClient.toQueryResult("ws_CO_1", Map.of(
            "ResponseCode", "0", "ResponseDescription", "ok", "MerchantRequestID", "m", "CheckoutRequestID", "ws_CO_1",
            "ResultCode", "0", "ResultDesc", "The service request is processed successfully."));

        assertThat(result.resultCode()).isEqualTo("0");
        assertThat(result.resultDesc()).contains("processed successfully");
        assertThat(result.processing()).isFalse();
        assertThat(result.checkoutRequestId()).isEqualTo("ws_CO_1");
    }

    @Test
    void aNumericResultCodeIsReadTheSameWayAsATextOne() {
        StkQueryResult result = MpesaClient.toQueryResult("ws_CO_2", Map.of(
            "ResponseCode", 0, "ResultCode", 1032, "ResultDesc", "Request cancelled by user"));

        assertThat(result.resultCode()).isEqualTo("1032");
        assertThat(result.resultDesc()).isEqualTo("Request cancelled by user");
    }

    @Test
    void theStillProcessingErrorIsRecognisedFromItsCode() {
        assertThat(MpesaClient.isStillProcessing(
            "{\"requestId\":\"\",\"errorCode\":\"500.001.1001\",\"errorMessage\":\"The transaction is being processed\"}"))
            .isTrue();
        assertThat(MpesaClient.isStillProcessing("{\"errorCode\":\"404.001.03\",\"errorMessage\":\"Invalid Access Token\"}"))
            .isFalse();
        assertThat(MpesaClient.isStillProcessing("")).isFalse();
        assertThat(MpesaClient.isStillProcessing(null)).isFalse();
    }

    @Test
    void anAnswerThatDoesNotSayWhatHappenedIsRefusedNotGuessedAt() {
        assertThatThrownBy(() -> MpesaClient.toQueryResult("x", Map.of("ResponseCode", "1", "ResponseDescription", "bad")))
            .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> MpesaClient.toQueryResult("x", null))
            .isInstanceOf(IllegalStateException.class);
    }
}
