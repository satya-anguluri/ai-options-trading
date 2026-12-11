package com.aioptionstrading.marketdata;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * A past or scheduled earnings report.
 *
 * @param timing            {@code premarket}, {@code postmarket} or {@code unknown}
 * @param dateConfirmed     true when the company announced the date, false when it is estimated
 * @param expectedMovePct   the options market's expected move as a decimal of price
 */
public record EarningsReport(
        String ticker,
        LocalDate reportDate,
        String timing,
        boolean dateConfirmed,
        BigDecimal actualEps,
        BigDecimal estimatedEps,
        BigDecimal expectedMovePct,
        BigDecimal moveAfterOneDayPct,
        DataProvenance provenance) {
}
