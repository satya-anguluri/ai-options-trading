package com.aioptionstrading.recovery;

import com.aioptionstrading.market.OccSymbol;
import java.util.Objects;

/** One leg of a position as opened: the contract and its contracts per strategy unit. */
public record PositionLeg(OccSymbol contract, int ratio) {
    public PositionLeg {
        Objects.requireNonNull(contract, "contract");
        if (ratio <= 0) {
            throw new IllegalArgumentException("Ratio must be positive");
        }
    }
}
