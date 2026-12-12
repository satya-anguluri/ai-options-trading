package com.aioptionstrading.paper;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * What a paper portfolio must show before anyone considers it for live trading. Meeting it only
 * makes a portfolio ready for review; live trading needs its own, separate authorization.
 *
 * @param minTradingDays  days with at least one equity reading
 * @param minClosedTrades positions opened and fully closed
 * @param maxDrawdown     the largest fall from a peak allowed, as a fraction
 */
public record ValidationPolicy(String version, int minTradingDays, int minClosedTrades, BigDecimal maxDrawdown,
        boolean requireProfitAfterCosts) {

    public ValidationPolicy {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(maxDrawdown, "maxDrawdown");
        if (minTradingDays < 1 || minClosedTrades < 0) {
            throw new IllegalArgumentException("The validation period needs at least one day");
        }
    }

    public static ValidationPolicy defaults() {
        return new ValidationPolicy("paper-validation-v1", 40, 20, new BigDecimal("0.20"), true);
    }
}
