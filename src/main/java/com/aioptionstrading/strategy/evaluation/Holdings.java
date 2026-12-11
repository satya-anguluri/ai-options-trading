package com.aioptionstrading.strategy.evaluation;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * What the account already holds in one underlying, and its cash: decides which covered strategies
 * apply.
 *
 * @param shares shares held
 * @param cash cash free for new positions
 * @param sharesCoveringCalls shares already committed to covering existing short calls; they still
 *     count for protective puts but cannot cover another short call
 */
public record Holdings(long shares, BigDecimal cash, long sharesCoveringCalls) {

    public Holdings {
        Objects.requireNonNull(cash, "cash");
        if (sharesCoveringCalls < 0 || sharesCoveringCalls > Math.max(shares, 0)) {
            throw new IllegalArgumentException("Committed shares must be between 0 and the shares held");
        }
    }

    public Holdings(long shares, BigDecimal cash) {
        this(shares, cash, 0);
    }

    public static Holdings cashOnly(BigDecimal cash) {
        return new Holdings(0, cash, 0);
    }

    /** Shares free to cover a new short call. */
    public long sharesFreeForCalls() {
        return Math.max(shares, 0) - sharesCoveringCalls;
    }
}
