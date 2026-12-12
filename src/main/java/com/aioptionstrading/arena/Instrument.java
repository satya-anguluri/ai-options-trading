package com.aioptionstrading.arena;

import com.aioptionstrading.market.OptionRight;
import java.time.LocalDate;
import java.util.Objects;

/** A listed option in the historical dataset, quoted by its {@link #key()}. */
public record Instrument(String key, String underlying, OptionRight right, LocalDate expiry, double strike,
        int multiplier) {

    public Instrument {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(underlying, "underlying");
        Objects.requireNonNull(right, "right");
        Objects.requireNonNull(expiry, "expiry");
        if (multiplier < 1 || !(strike > 0)) {
            throw new IllegalArgumentException("Bad instrument " + key);
        }
    }

    /** Value at expiry per share for an underlying price. */
    public double intrinsic(double underlyingPrice) {
        return right == OptionRight.CALL ? Math.max(0, underlyingPrice - strike) : Math.max(0, strike - underlyingPrice);
    }
}
