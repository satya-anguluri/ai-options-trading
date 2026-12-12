package com.aioptionstrading.arena;

import java.time.LocalDate;

/** One day's prices for an underlying. */
public record Bar(LocalDate date, double open, double high, double low, double close) {

    public Bar {
        if (!(close > 0) || !(open > 0) || high < low) {
            throw new IllegalArgumentException("Bad bar on " + date);
        }
    }
}
