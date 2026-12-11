package com.aioptionstrading.strategy.evaluation;

import java.math.BigDecimal;

/**
 * Minimum liquidity for an option leg: maximum bid-ask spread as a fraction of the mid, minimum
 * open interest and minimum daily volume. A leg past a limit is a warning; past twice the spread
 * limit, at under half the open interest, or with no bid, it fails.
 */
public record LiquidityPolicy(BigDecimal maxSpreadFraction, long minOpenInterest, long minVolume) {

    public static LiquidityPolicy defaults() {
        return new LiquidityPolicy(new BigDecimal("0.10"), 500, 50);
    }
}
