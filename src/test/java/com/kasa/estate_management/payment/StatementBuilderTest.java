package com.kasa.estate_management.payment;

import com.kasa.estate_management.payment.dto.StatementDtos.StatementLine;
import com.kasa.estate_management.payment.service.StatementBuilder;
import com.kasa.estate_management.payment.service.StatementBuilder.Entry;
import com.kasa.estate_management.payment.service.StatementBuilder.Result;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class StatementBuilderTest {

    private static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");

    private static Instant at(String dateTime) {
        return LocalDateTime.parse(dateTime).atZone(NAIROBI).toInstant();
    }

    private static Entry invoice(String when, String amount) {
        return new Entry(at(when), 0, "INVOICE", "Invoice " + when, new BigDecimal(amount), BigDecimal.ZERO,
            UUID.randomUUID(), null);
    }

    private static Entry payment(String when, String amount) {
        return new Entry(at(when), 1, "PAYMENT", "Payment " + when, BigDecimal.ZERO, new BigDecimal(amount),
            UUID.randomUUID(), UUID.randomUUID());
    }

    @Test
    void theBalanceRunsFromWhatIsOwedDownToWhatIsStillOwed() {
        Result result = StatementBuilder.build(List.of(
            payment("2026-11-20T09:00:00", "6000"),
            invoice("2026-11-01T08:00:00", "10000"),
            payment("2026-11-10T09:00:00", "4000")), null, null);

        assertThat(result.lines()).extracting(StatementLine::balance)
            .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
            .containsExactly(new BigDecimal("10000"), new BigDecimal("6000"), BigDecimal.ZERO);
        assertThat(result.totalCharges()).isEqualByComparingTo("10000");
        assertThat(result.totalPayments()).isEqualByComparingTo("10000");
        assertThat(result.opening()).isEqualByComparingTo("0");
        assertThat(result.closing()).isEqualByComparingTo("0");
        assertThat(result.lines().get(0).payment()).isNull();
        assertThat(result.lines().get(1).charge()).isNull();
    }

    @Test
    void atTheSameMomentTheChargeComesBeforeThePaymentSoTheBalanceNeverGoesNegative() {
        Result result = StatementBuilder.build(List.of(
            payment("2026-11-01T08:00:00", "3000"),
            invoice("2026-11-01T08:00:00", "3000")), null, null);

        assertThat(result.lines().get(0).kind()).isEqualTo("INVOICE");
        assertThat(result.lines().get(0).balance()).isEqualByComparingTo("3000");
        assertThat(result.lines().get(1).balance()).isEqualByComparingTo("0");
    }

    @Test
    void everythingBeforeTheStartDateBecomesTheOpeningBalance() {
        List<Entry> all = List.of(
            invoice("2026-11-01T08:00:00", "10000"),
            payment("2026-11-10T09:00:00", "4000"),
            payment("2026-11-20T09:00:00", "6000"));

        Result result = StatementBuilder.build(all, LocalDate.of(2026, 11, 15), null);

        assertThat(result.opening()).isEqualByComparingTo("6000");
        assertThat(result.lines()).hasSize(1);
        assertThat(result.lines().get(0).balance()).isEqualByComparingTo("0");
        assertThat(result.closing()).isEqualByComparingTo("0");
        assertThat(result.totalPayments()).isEqualByComparingTo("6000");
        assertThat(result.totalCharges()).isEqualByComparingTo("0");
    }

    @Test
    void nothingAfterTheEndDateIsCountedAndTheClosingBalanceStopsThere() {
        List<Entry> all = List.of(
            invoice("2026-11-01T08:00:00", "10000"),
            payment("2026-11-10T09:00:00", "4000"),
            payment("2026-11-20T09:00:00", "6000"));

        Result result = StatementBuilder.build(all, null, LocalDate.of(2026, 11, 12));

        assertThat(result.lines()).hasSize(2);
        assertThat(result.closing()).isEqualByComparingTo("6000");
        assertThat(StatementBuilder.build(all, LocalDate.of(2099, 1, 1), null).closing()).isEqualByComparingTo("0");
    }

    @Test
    void daysAreNairobiDaysNotUtcDays() {
        // 23:30 UTC on 9 November is 02:30 on 10 November in Nairobi
        Entry lateNight = new Entry(Instant.parse("2026-11-09T23:30:00Z"), 0, "INVOICE", "Late", new BigDecimal("500"),
            BigDecimal.ZERO, UUID.randomUUID(), null);

        Result onTenth = StatementBuilder.build(List.of(lateNight), LocalDate.of(2026, 11, 10), LocalDate.of(2026, 11, 10));
        Result onNinth = StatementBuilder.build(List.of(lateNight), LocalDate.of(2026, 11, 9), LocalDate.of(2026, 11, 9));

        assertThat(onTenth.lines()).hasSize(1);
        assertThat(onTenth.lines().get(0).date()).isEqualTo(LocalDate.of(2026, 11, 10));
        assertThat(onNinth.lines()).isEmpty();
    }

    @Test
    void noActivityMeansZeroEverywhere() {
        Result result = StatementBuilder.build(List.of(), null, null);

        assertThat(result.lines()).isEmpty();
        assertThat(result.opening()).isEqualByComparingTo("0");
        assertThat(result.closing()).isEqualByComparingTo("0");
    }
}
