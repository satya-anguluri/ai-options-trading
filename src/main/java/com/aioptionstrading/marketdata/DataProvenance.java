package com.aioptionstrading.marketdata;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Where a piece of market data came from and how fresh it is.
 *
 * @param provider   the data provider, e.g. {@code unusual_whales}
 * @param endpoint   the provider endpoint or stream channel, without credentials
 * @param asOf       when the provider says the value was true (last trade, publish time), or
 *                   {@code null} when the provider gives no timestamp
 * @param receivedAt when this platform received it
 */
public record DataProvenance(String provider, String endpoint, Instant asOf, Instant receivedAt) {

    public DataProvenance {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(endpoint, "endpoint");
        Objects.requireNonNull(receivedAt, "receivedAt");
    }

    /** Age of the value at {@code now}, measured from {@link #asOf()} or, when that is unknown, from receipt. */
    public Duration ageAt(Instant now) {
        Instant reference = asOf != null ? asOf : receivedAt;
        Duration age = Duration.between(reference, now);
        return age.isNegative() ? Duration.ZERO : age;
    }

    /**
     * True when the value is older than {@code maxAge}. A value with no provider timestamp is
     * treated as stale, because its freshness cannot be shown.
     */
    public boolean isStaleAt(Instant now, Duration maxAge) {
        return asOf == null || ageAt(now).compareTo(maxAge) > 0;
    }
}
