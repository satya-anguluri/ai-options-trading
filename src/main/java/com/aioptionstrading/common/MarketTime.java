package com.aioptionstrading.common;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * US listed options trade and settle on New York dates. Timestamps are stored in UTC; trading
 * and settlement dates are derived in this zone so a 9 p.m. New York event lands on the right day.
 */
public final class MarketTime {

    public static final ZoneId ZONE = ZoneId.of("America/New_York");

    private MarketTime() {
    }

    public static LocalDate today(Clock clock) {
        return LocalDate.now(clock.withZone(ZONE));
    }
}
