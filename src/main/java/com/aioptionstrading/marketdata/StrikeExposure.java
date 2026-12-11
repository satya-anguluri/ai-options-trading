package com.aioptionstrading.marketdata;

import java.math.BigDecimal;

/**
 * Greek exposure at one strike of a ticker, as of the strike's last recalculation. Strikes in one
 * profile can be recalculated at different times and prices, so each carries its own.
 *
 * @param spotPrice the underlying price used for this strike's last recalculation
 */
public record StrikeExposure(
        String ticker,
        BigDecimal strike,
        BigDecimal spotPrice,
        GreekExposure gamma,
        GreekExposure delta,
        GreekExposure charm,
        GreekExposure vanna,
        DataProvenance provenance) {
}
