package com.aioptionstrading.strategy.evaluation;

import java.math.BigDecimal;

/**
 * Greeks of one strategy unit in underlying units (multiplier applied): delta in shares, gamma in
 * shares per $1, theta in $ per day, vega in $ per volatility point. {@code modeled} is true when
 * any leg's Greeks were computed by the model instead of supplied by the provider.
 */
public record PositionGreeks(BigDecimal delta, BigDecimal gamma, BigDecimal theta, BigDecimal vega,
        boolean modeled) {
}
