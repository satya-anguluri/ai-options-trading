package com.aioptionstrading.broker;

import java.time.Instant;
import java.util.Objects;

/** Whether the market is open now, as the broker reports it. */
public record MarketClock(Instant timestamp, boolean open, Instant nextOpen, Instant nextClose) {

    public MarketClock {
        Objects.requireNonNull(timestamp, "timestamp");
    }
}
