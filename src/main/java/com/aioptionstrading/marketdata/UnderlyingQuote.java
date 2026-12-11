package com.aioptionstrading.marketdata;

import java.math.BigDecimal;

/** Latest price state for a stock or ETF. Prices may be null when the provider omits them. */
public record UnderlyingQuote(
        String ticker,
        BigDecimal last,
        BigDecimal open,
        BigDecimal high,
        BigDecimal low,
        BigDecimal previousClose,
        Long totalVolume,
        String session,
        DataProvenance provenance) {
}
