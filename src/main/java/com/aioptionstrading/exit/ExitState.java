package com.aioptionstrading.exit;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * What the engine remembers about a position between evaluations: the best gain per unit seen on a
 * fresh quote, and the units held when management began, so a partial sale is offered once and only
 * until one has filled.
 */
public record ExitState(BigDecimal highWaterGain, int unitsAtStart) {

    public ExitState {
        Objects.requireNonNull(highWaterGain, "highWaterGain");
        if (unitsAtStart <= 0) {
            throw new IllegalArgumentException("unitsAtStart must be positive");
        }
    }

    /** Before any fresh quote: no best gain yet, so nothing seen only on a stale quote can count. */
    public static ExitState start(ManagedPosition position) {
        return new ExitState(BigDecimal.ZERO, position.units());
    }

    ExitState observe(BigDecimal gain) {
        return gain.compareTo(highWaterGain) > 0 ? new ExitState(gain, unitsAtStart) : this;
    }
}
