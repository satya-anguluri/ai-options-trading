package com.aioptionstrading.reporting;

import com.aioptionstrading.common.MarketTime;
import com.aioptionstrading.decision.EvidenceType;
import com.aioptionstrading.paper.LedgerEntry;
import com.aioptionstrading.paper.PerformanceLedger;
import com.aioptionstrading.paper.PerformanceLedger.ClosedTrade;
import com.aioptionstrading.performance.PeriodType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Splits a ledger into daily, weekly or monthly results. Every figure comes from the ledger, and the
 * report checks that its periods add up to the ledger's own net result, so a report can never show a
 * total the record does not support. Weeks start on Monday; days are New York days.
 */
public final class PerformanceReporter {

    private PerformanceReporter() {
    }

    public static PerformanceReport report(PerformanceLedger ledger, PeriodType type, EvidenceType label) {
        Objects.requireNonNull(label, "label");
        List<LedgerEntry> entries = ledger.entries();
        PerformanceLedger.Summary summary = ledger.summary();
        TreeMap<LocalDate, Bucket> buckets = new TreeMap<>();
        for (LedgerEntry e : entries) {
            LocalDate day = e.kind() == LedgerEntry.Kind.OPERATING_COST ? LocalDate.parse(e.ref()) : dayOf(e.at());
            Bucket b = buckets.computeIfAbsent(startOf(day, type), s -> new Bucket(s, endOf(s, type)));
            switch (e.kind()) {
                case COMMISSION -> b.commissions = b.commissions.add(e.amount().negate());
                case OPERATING_COST -> b.operating = b.operating.add(e.amount().negate());
                case EQUITY -> b.equities.add(e.amount());
                default -> {
                }
            }
        }
        for (ClosedTrade t : summary.closedTrades()) {
            LocalDate start = startOf(dayOf(t.closed()), type);
            buckets.computeIfAbsent(start, s -> new Bucket(s, endOf(s, type))).trades.add(t);
        }

        List<PeriodPerformance> periods = new ArrayList<>();
        BigDecimal previous = ledger.startingCash();
        BigDecimal total = BigDecimal.ZERO;
        for (Bucket b : buckets.values()) {
            BigDecimal end = b.equities.isEmpty() ? previous : b.equities.get(b.equities.size() - 1);
            BigDecimal result = end.subtract(previous);
            BigDecimal net = result.subtract(b.operating);
            total = total.add(net);
            periods.add(new PeriodPerformance(type, b.start, b.end, label, previous, end, result, b.commissions,
                    b.operating, net, b.trades, drawdown(previous, b.equities)));
            previous = end;
        }
        BigDecimal ledgerNet = summary.netAfterCosts();
        return new PerformanceReport(ledger.portfolio(), label, type, periods, total, ledgerNet,
                total.compareTo(ledgerNet) == 0);
    }

    static LocalDate startOf(LocalDate day, PeriodType type) {
        return switch (type) {
            case DAILY -> day;
            case WEEKLY -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case MONTHLY -> day.withDayOfMonth(1);
        };
    }

    static LocalDate endOf(LocalDate start, PeriodType type) {
        return switch (type) {
            case DAILY -> start;
            case WEEKLY -> start.plusDays(6);
            case MONTHLY -> start.with(TemporalAdjusters.lastDayOfMonth());
        };
    }

    private static LocalDate dayOf(Instant at) {
        return at.atZone(MarketTime.ZONE).toLocalDate();
    }

    private static BigDecimal drawdown(BigDecimal opening, List<BigDecimal> equities) {
        BigDecimal peak = opening;
        BigDecimal worst = BigDecimal.ZERO;
        for (BigDecimal e : equities) {
            peak = peak.max(e);
            if (peak.signum() > 0) {
                worst = worst.max(peak.subtract(e).divide(peak, 6, RoundingMode.HALF_EVEN));
            }
        }
        return worst;
    }

    private static final class Bucket {
        final LocalDate start;
        final LocalDate end;
        BigDecimal commissions = BigDecimal.ZERO;
        BigDecimal operating = BigDecimal.ZERO;
        final List<BigDecimal> equities = new ArrayList<>();
        final List<ClosedTrade> trades = new ArrayList<>();

        Bucket(LocalDate start, LocalDate end) {
            this.start = start;
            this.end = end;
        }
    }
}
