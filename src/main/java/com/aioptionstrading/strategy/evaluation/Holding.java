package com.aioptionstrading.strategy.evaluation;

import com.aioptionstrading.market.OccSymbol;
import java.util.Objects;

/**
 * A signed quantity held in one underlying: shares when {@code option} is null, otherwise option
 * contracts. Negative quantities are short. {@code deliverableShares} is the shares one contract
 * delivers: 100 for standard contracts, something else after a corporate action adjusts them.
 */
public record Holding(OccSymbol option, long quantity, int deliverableShares) {

    public static final int STANDARD_DELIVERABLE = 100;

    public Holding {
        if (option != null && deliverableShares <= 0) {
            throw new IllegalArgumentException("Deliverable shares must be positive");
        }
    }

    public static Holding shares(long quantity) {
        return new Holding(null, quantity, 1);
    }

    public static Holding contracts(OccSymbol option, long quantity) {
        return new Holding(Objects.requireNonNull(option, "option"), quantity, STANDARD_DELIVERABLE);
    }

    public static Holding adjustedContracts(OccSymbol option, long quantity, int deliverableShares) {
        return new Holding(Objects.requireNonNull(option, "option"), quantity, deliverableShares);
    }

    public boolean isShares() {
        return option == null;
    }
}
