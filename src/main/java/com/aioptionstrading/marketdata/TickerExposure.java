package com.aioptionstrading.marketdata;

import java.math.BigDecimal;

/**
 * A ticker's total Greek exposure in dollars per 1% move in the underlying, as of one
 * recalculation.
 *
 * @param spotPrice the underlying price the totals were calculated at
 */
public record TickerExposure(
        String ticker,
        BigDecimal spotPrice,
        Measure gamma,
        Measure delta,
        Measure charm,
        Measure vanna,
        DataProvenance provenance) {

    /**
     * One Greek's exposure three ways.
     *
     * @param byOpenInterest weighted by open interest
     * @param byVolume       weighted by the session's volume
     * @param directional    from the session's volume signed by trade side, or null where the
     *                       provider gives none (delta)
     */
    public record Measure(BigDecimal byOpenInterest, BigDecimal byVolume, BigDecimal directional) {
    }
}
