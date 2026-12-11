package com.aioptionstrading.marketdata;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One point on a ticker's implied volatility term structure.
 *
 * @param days               days to expiry the point is interpolated to
 * @param impliedVolatility  annualized IV as a decimal (0.30 = 30%)
 * @param impliedMove        expected move over {@code days} as a decimal of price
 * @param percentile         where today's IV sits in its own history, 0 to 100
 */
public record ImpliedVolatilityPoint(
        String ticker,
        LocalDate tradingDate,
        int days,
        BigDecimal impliedVolatility,
        BigDecimal impliedMove,
        BigDecimal percentile,
        DataProvenance provenance) {
}
