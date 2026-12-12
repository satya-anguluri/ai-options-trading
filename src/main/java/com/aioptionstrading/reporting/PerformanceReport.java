package com.aioptionstrading.reporting;

import com.aioptionstrading.decision.EvidenceType;
import com.aioptionstrading.performance.PeriodType;
import java.math.BigDecimal;
import java.util.List;

/**
 * A portfolio's results by period, labelled with where they came from.
 *
 * @param ledgerNet  the ledger's own net result after costs
 * @param reconciles whether the periods add up exactly to {@code ledgerNet}
 */
public record PerformanceReport(String portfolio, EvidenceType label, PeriodType type, List<PeriodPerformance> periods,
        BigDecimal totalNet, BigDecimal ledgerNet, boolean reconciles) {

    public PerformanceReport {
        periods = List.copyOf(periods);
    }
}
