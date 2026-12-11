package com.aioptionstrading.strategy.evaluation;

import java.math.BigDecimal;
import java.util.Objects;

/** What the account already holds in one underlying, and its cash: decides which covered strategies apply. */
public record Holdings(long shares, BigDecimal cash) {

    public Holdings {
        Objects.requireNonNull(cash, "cash");
    }

    public static Holdings cashOnly(BigDecimal cash) {
        return new Holdings(0, cash);
    }
}
