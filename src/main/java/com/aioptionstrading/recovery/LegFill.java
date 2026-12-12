package com.aioptionstrading.recovery;

import com.aioptionstrading.market.OccSymbol;
import java.util.Objects;

/**
 * Contracts of one leg that actually filled in a closing order. {@code ratio} is the leg's contracts
 * per strategy unit, so a 1x2 ratio spread has legs of ratio 1 and 2.
 */
public record LegFill(OccSymbol contract, int ratio, int filledContracts) {
    public LegFill {
        Objects.requireNonNull(contract, "contract");
        if (ratio <= 0 || filledContracts < 0) {
            throw new IllegalArgumentException("Ratio must be positive and fills not negative");
        }
    }
}
