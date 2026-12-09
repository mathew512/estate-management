package com.kasa.estate_management.payment.service;

import com.kasa.estate_management.payment.dto.StatementDtos.StatementLine;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Turns invoices and payments into statement rows with a running balance. No database, no Spring. */
public final class StatementBuilder {

    private static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");

    /** order: 0 for an invoice, 1 for a payment, so that at the same moment the charge comes first. */
    public record Entry(Instant at, int order, String kind, String description,
                        BigDecimal charge, BigDecimal payment, UUID invoiceId, UUID paymentId) {}

    public record Result(BigDecimal opening, List<StatementLine> lines,
                         BigDecimal totalCharges, BigDecimal totalPayments, BigDecimal closing) {}

    private StatementBuilder() {}

    /**
     * Rows inside [from, to] (either may be null), in date order. Everything before {@code from} is folded
     * into the opening balance. Days are Nairobi days. A positive balance is what the tenant owes.
     */
    public static Result build(List<Entry> entries, LocalDate from, LocalDate to) {
        List<Entry> sorted = entries.stream()
            .sorted(Comparator.comparing(Entry::at)
                .thenComparingInt(Entry::order)
                .thenComparing(Entry::description))
            .toList();

        BigDecimal running = BigDecimal.ZERO;
        BigDecimal opening = BigDecimal.ZERO;
        BigDecimal charges = BigDecimal.ZERO;
        BigDecimal payments = BigDecimal.ZERO;
        List<StatementLine> lines = new ArrayList<>();

        for (Entry e : sorted) {
            LocalDate day = e.at().atZone(NAIROBI).toLocalDate();
            BigDecimal net = e.charge().subtract(e.payment());

            if (from != null && day.isBefore(from)) {
                running = running.add(net);
                opening = running;
                continue;
            }
            if (to != null && day.isAfter(to)) {
                break; // sorted by time, so everything after this is later still
            }

            running = running.add(net);
            charges = charges.add(e.charge());
            payments = payments.add(e.payment());
            lines.add(new StatementLine(day, e.kind(), e.description(),
                e.charge().signum() == 0 ? null : e.charge(),
                e.payment().signum() == 0 ? null : e.payment(),
                running, e.invoiceId(), e.paymentId()));
        }
        return new Result(opening, lines, charges, payments, running);
    }
}
