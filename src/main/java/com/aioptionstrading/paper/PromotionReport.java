package com.aioptionstrading.paper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * The result of a paper validation period. {@code readyForReview} never turns on live trading; it
 * says the record meets the policy and a person may review it.
 */
public record PromotionReport(String portfolio, String strategyVariant, String policyVersion, Instant from,
        Instant to, int tradingDays, int closedTrades, long wins, long losses, BigDecimal startingCash,
        BigDecimal equity, BigDecimal commissions, BigDecimal operatingCosts, BigDecimal netAfterCosts,
        BigDecimal maxDrawdown, boolean readyForReview, List<String> reasons, List<String> fillAssumptions) {

    public PromotionReport {
        reasons = List.copyOf(reasons);
        fillAssumptions = List.copyOf(fillAssumptions);
    }
}
