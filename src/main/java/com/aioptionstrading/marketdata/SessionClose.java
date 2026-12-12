package com.aioptionstrading.marketdata;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * The regular-session closing price for one trading date. Unlike a quote's latest price, this never
 * includes pre-market or after-hours trades.
 *
 * @param close the last regular-session price, or {@code null} when the provider gave none
 */
public record SessionClose(String ticker, LocalDate tradingDate, BigDecimal close, DataProvenance provenance) {

    public SessionClose {
        Objects.requireNonNull(ticker, "ticker");
        Objects.requireNonNull(tradingDate, "tradingDate");
        Objects.requireNonNull(provenance, "provenance");
    }
}
