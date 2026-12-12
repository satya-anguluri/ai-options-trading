package com.aioptionstrading.recovery;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * An account's cash and its claims on it, in one currency.
 *
 * @param settledCash cash that has settled
 * @param collateral cash held as collateral for open short positions
 * @param pendingOrders cash reserved for orders not yet filled
 * @param reserve cash the operator keeps aside on purpose
 * @param obligations known payments still due, such as fees, assignment or taxes set aside
 * @param contributed the operator's own money still in the account (see
 *     {@link WithdrawalService#principal}), so profit can be told apart from it
 * @param equity what the whole account is worth now, positions included
 */
public record CashPosition(BigDecimal settledCash, BigDecimal collateral, BigDecimal pendingOrders, BigDecimal reserve,
        BigDecimal obligations, BigDecimal contributed, BigDecimal equity) {

    public CashPosition {
        Stream.of(settledCash, collateral, pendingOrders, reserve, obligations, contributed, equity)
                .forEach(v -> Objects.requireNonNull(v, "cash figures must not be null"));
        if (Stream.of(collateral, pendingOrders, reserve, obligations).anyMatch(v -> v.signum() < 0)) {
            throw new IllegalArgumentException("Claims on cash must not be negative");
        }
    }

    /** Settled cash nothing else has a claim on; never negative. */
    public BigDecimal free() {
        return settledCash.subtract(collateral).subtract(pendingOrders).subtract(reserve).subtract(obligations)
                .max(BigDecimal.ZERO);
    }

    /** Gain over what the operator put in; never negative. */
    public BigDecimal profit() {
        return equity.subtract(contributed).max(BigDecimal.ZERO);
    }
}
