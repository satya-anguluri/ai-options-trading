package com.aioptionstrading.broker;

import com.aioptionstrading.market.ExerciseStyle;
import com.aioptionstrading.market.OccSymbol;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * A listed contract the broker knows about.
 *
 * @param brokerContractId the broker's own id for the contract
 * @param multiplier       shares per contract, as the broker reports it (usually 100; adjusted
 *                         contracts after a corporate action can differ)
 */
public record BrokerOptionContract(
        String brokerContractId,
        OccSymbol symbol,
        String underlying,
        ExerciseStyle style,
        BigDecimal multiplier,
        boolean tradable,
        BigDecimal closePrice,
        Long openInterest) {

    public BrokerOptionContract {
        Objects.requireNonNull(symbol, "symbol");
        Objects.requireNonNull(multiplier, "multiplier");
        if (multiplier.signum() <= 0) {
            throw new IllegalArgumentException("multiplier must be positive");
        }
    }

    /** The multiplier as a whole number, or an error for a contract whose deliverable is fractional. */
    public int wholeMultiplier() {
        return multiplier.intValueExact();
    }
}
