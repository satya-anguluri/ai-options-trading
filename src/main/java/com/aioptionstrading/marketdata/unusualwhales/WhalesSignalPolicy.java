package com.aioptionstrading.marketdata.unusualwhales;

import java.math.BigDecimal;

/**
 * Thresholds for reading direction and volatility from Unusual Whales data. These are starting
 * points to tune in the trial, not findings.
 *
 * @param targetDays         the IV term-structure horizon used for the volatility read and outlook, in
 *                           the provider's horizon days (see {@code ImpliedVolatilityPoint.days})
 * @param highIvPercentile   IV percentile (0 to 100) at or above which volatility counts as high
 * @param lowIvPercentile    IV percentile at or below which volatility counts as low
 * @param minFlowAlerts      fewest flow alerts needed before flow says anything about direction
 * @param minFlowPremium     least directional premium, in dollars, needed for the same
 * @param bullishShare       bullish share of directional premium at or above which flow is bullish
 * @param bearishShare       bullish share at or below which flow is bearish
 */
public record WhalesSignalPolicy(int targetDays, double highIvPercentile, double lowIvPercentile, int minFlowAlerts,
        BigDecimal minFlowPremium, double bullishShare, double bearishShare) {

    public WhalesSignalPolicy {
        if (targetDays < 1) {
            throw new IllegalArgumentException("targetDays must be positive");
        }
        if (lowIvPercentile < 0 || highIvPercentile > 100 || lowIvPercentile >= highIvPercentile) {
            throw new IllegalArgumentException("IV percentile bands must satisfy 0 <= low < high <= 100");
        }
        if (bearishShare < 0 || bullishShare > 1 || bearishShare >= bullishShare) {
            throw new IllegalArgumentException("Flow shares must satisfy 0 <= bearish < bullish <= 1");
        }
        if (minFlowAlerts < 1 || minFlowPremium == null || minFlowPremium.signum() < 0) {
            throw new IllegalArgumentException("Flow minimums must be positive");
        }
    }

    public static WhalesSignalPolicy defaults() {
        return new WhalesSignalPolicy(30, 70, 30, 3, new BigDecimal("250000"), 0.65, 0.35);
    }
}
