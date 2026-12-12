package com.aioptionstrading.broker;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Objects;

/** A day the market is open, with its regular session in New York time. */
public record TradingDay(LocalDate date, ZonedDateTime open, ZonedDateTime close, LocalDate settlementDate) {

    public TradingDay {
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(open, "open");
        Objects.requireNonNull(close, "close");
        if (!close.isAfter(open)) {
            throw new IllegalArgumentException("Close must be after open on " + date);
        }
    }

    /** True for a short session, such as the day after Thanksgiving. */
    public boolean isEarlyClose() {
        return close.toLocalTime().isBefore(java.time.LocalTime.of(16, 0));
    }
}
