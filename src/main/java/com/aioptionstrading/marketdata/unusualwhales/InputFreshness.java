package com.aioptionstrading.marketdata.unusualwhales;

import java.time.Duration;
import java.util.Objects;

/**
 * How old Unusual Whales inputs may be before strategy evaluation should not rely on them.
 *
 * @param maxPriceAge the oldest underlying price, measured from the provider's tape time
 * @param maxIvAge    the oldest IV term structure, measured from the close of its trading date
 */
public record InputFreshness(Duration maxPriceAge, Duration maxIvAge) {

    public InputFreshness {
        Objects.requireNonNull(maxPriceAge, "maxPriceAge");
        Objects.requireNonNull(maxIvAge, "maxIvAge");
        if (maxPriceAge.isNegative() || maxPriceAge.isZero() || maxIvAge.isNegative() || maxIvAge.isZero()) {
            throw new IllegalArgumentException("Freshness limits must be positive");
        }
    }

    /**
     * A price at most 15 minutes old, for use while the market is open, and IV at most 4 days
     * past its close, which spans a three-day weekend until the next close is published.
     * Research outside market hours should pass a longer price limit on purpose.
     */
    public static InputFreshness defaults() {
        return new InputFreshness(Duration.ofMinutes(15), Duration.ofDays(4));
    }
}
