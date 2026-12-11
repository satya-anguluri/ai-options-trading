package com.aioptionstrading.marketdata;

import java.math.BigDecimal;

/** Market-wide net options premium for one interval, a read on overall bullish or bearish flow. */
public record MarketTidePoint(
        BigDecimal netCallPremium,
        BigDecimal netPutPremium,
        Long netVolume,
        DataProvenance provenance) {
}
