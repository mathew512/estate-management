package com.kasa.estate_management.payment.mpesa;

import com.kasa.estate_management.payment.mpesa.MpesaClient.StkQueryResult;
import com.kasa.estate_management.payment.mpesa.MpesaStatusChecker.Outcome;
import com.kasa.estate_management.payment.service.PaymentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MpesaStatusCheckerTest {

    private final MpesaClient client = mock(MpesaClient.class);
    private final PaymentService payments = mock(PaymentService.class);
    private final MpesaStatusChecker checker = new MpesaStatusChecker(client, payments);
    private final UUID id = UUID.randomUUID();

    @BeforeEach
    void configured() {
        when(client.isConfigured()).thenReturn(true);
        when(payments.pendingMpesaCheckoutId(id)).thenReturn(Optional.of("ws_CO_1"));
    }

    @Test
    void doesNothingWhenMpesaIsNotConfigured() {
        when(client.isConfigured()).thenReturn(false);

        assertThat(checker.check(id)).isEqualTo(Outcome.UNAVAILABLE);

        verifyNoInteractions(payments);
        verify(client, never()).stkQuery(anyString());
    }

    @Test
    void doesNotAskAboutAPaymentThatIsNotWaiting() {
        when(payments.pendingMpesaCheckoutId(id)).thenReturn(Optional.empty());

        assertThat(checker.check(id)).isEqualTo(Outcome.NOT_PENDING);

        verify(client, never()).stkQuery(anyString());
        verify(payments, never()).recordStatusCheck(any());
    }

    @Test
    void aPromptThatIsStillBeingProcessedIsLeftAlone() {
        when(client.stkQuery("ws_CO_1")).thenReturn(new StkQueryResult("ws_CO_1", null, "processing", true));

        assertThat(checker.check(id)).isEqualTo(Outcome.STILL_PENDING);

        verify(payments).recordStatusCheck(id);
        verify(payments, never()).confirmFromStatusQuery(anyString());
        verify(payments, never()).handleMpesaCallback(anyString(), anyInt(), any(), any(), any());
    }

    @Test
    void aPaidPromptIsConfirmed() {
        when(client.stkQuery("ws_CO_1")).thenReturn(new StkQueryResult("ws_CO_1", "0", "processed successfully", false));

        assertThat(checker.check(id)).isEqualTo(Outcome.CONFIRMED);

        verify(payments).recordStatusCheck(id);
        verify(payments).confirmFromStatusQuery("ws_CO_1");
        verify(payments, never()).handleMpesaCallback(anyString(), anyInt(), any(), any(), any());
    }

    @Test
    void aCancelledPromptIsRecordedAsFailedWithSafaricomsReason() {
        when(client.stkQuery("ws_CO_1")).thenReturn(new StkQueryResult("ws_CO_1", "1032", "Request cancelled by user", false));

        assertThat(checker.check(id)).isEqualTo(Outcome.FAILED);

        verify(payments).handleMpesaCallback(eq("ws_CO_1"), eq(1032), eq("Request cancelled by user"), isNull(), isNull());
        verify(payments, never()).confirmFromStatusQuery(anyString());
    }

    @Test
    void whenSafaricomCannotBeReachedNothingChangesButTheAttemptIsCounted() {
        when(client.stkQuery("ws_CO_1")).thenThrow(new IllegalStateException("down"));

        assertThat(checker.check(id)).isEqualTo(Outcome.UNAVAILABLE);

        verify(payments).recordStatusCheck(id);
        verify(payments, never()).confirmFromStatusQuery(anyString());
        verify(payments, never()).handleMpesaCallback(anyString(), anyInt(), any(), any(), any());
    }

    @Test
    void aResultCodeThatCannotBeReadIsNeverTreatedAsSuccessOrFailure() {
        when(client.stkQuery("ws_CO_1")).thenReturn(new StkQueryResult("ws_CO_1", "abc", "odd", false));

        assertThat(checker.check(id)).isEqualTo(Outcome.UNAVAILABLE);

        verify(payments, never()).confirmFromStatusQuery(anyString());
        verify(payments, never()).handleMpesaCallback(anyString(), anyInt(), any(), any(), any());
    }
}
