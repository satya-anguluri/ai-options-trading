package com.aioptionstrading.strategy.evaluation;

import com.aioptionstrading.market.OccSymbol;

/**
 * A signed quantity held in one underlying: shares when {@code option} is null, otherwise option
 * contracts. Negative quantities are short.
 */
public record Holding(OccSymbol option, long quantity) {

    public static Holding shares(long quantity) {
        return new Holding(null, quantity);
    }

    public static Holding contracts(OccSymbol option, long quantity) {
        return new Holding(java.util.Objects.requireNonNull(option, "option"), quantity);
    }

    public boolean isShares() {
        return option == null;
    }
}
