package com.aioptionstrading.reporting;

import com.aioptionstrading.decision.EvidenceType;
import com.aioptionstrading.paper.PerformanceLedger.ClosedTrade;
import com.aioptionstrading.performance.PeriodType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * One day, week or month of a portfolio's results.
 *
 * @param tradingResult  change in equity over the period; commissions are already in it
 * @param net            trading result less the period's operating costs
 * @param trades         every position closed in the period, wins and losses alike
 * @param maxDrawdown    the largest fall from a peak reached within the period
 */
public record PeriodPerformance(PeriodType type, LocalDate start, LocalDate end, EvidenceType label,
        BigDecimal startEquity, BigDecimal endEquity, BigDecimal tradingResult, BigDecimal commissions,
        BigDecimal operatingCosts, BigDecimal net, List<ClosedTrade> trades, BigDecimal maxDrawdown) {

    public PeriodPerformance {
        trades = List.copyOf(trades);
    }

    public long wins() {
        return trades.stream().filter(ClosedTrade::win).count();
    }

    public long losses() {
        return trades.size() - wins();
    }
}
