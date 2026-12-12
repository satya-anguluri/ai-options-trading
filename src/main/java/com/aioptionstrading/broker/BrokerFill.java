package com.aioptionstrading.broker;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * One execution reported by the broker.
 *
 * @param brokerFillId   the broker's id for the execution, used to record it only once
 * @param brokerOrderId  the order (or, for a multi-leg order, the leg order) it executed
 * @param quantity       contracts (or shares) in this execution
 * @param price          per option or per share, before the multiplier
 * @param cumulativeQuantity filled so far on that order after this execution
 * @param leavesQuantity still open on that order after this execution
 */
public record BrokerFill(
        String brokerFillId,
        String brokerOrderId,
        String symbol,
        String side,
        int quantity,
        BigDecimal price,
        int cumulativeQuantity,
        int leavesQuantity,
        boolean partial,
        Instant executedAt) {

    public BrokerFill {
        Objects.requireNonNull(brokerFillId, "brokerFillId");
        Objects.requireNonNull(brokerOrderId, "brokerOrderId");
        Objects.requireNonNull(price, "price");
        Objects.requireNonNull(executedAt, "executedAt");
        if (quantity <= 0) {
            throw new IllegalArgumentException("Fill quantity must be positive");
        }
    }
}
