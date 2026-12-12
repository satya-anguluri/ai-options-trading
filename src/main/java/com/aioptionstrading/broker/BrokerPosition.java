package com.aioptionstrading.broker;

import com.aioptionstrading.market.OccSymbol;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * One open position at the broker.
 *
 * @param symbol        the broker's symbol: a ticker for shares, the compact OCC symbol for options
 * @param option        the parsed contract for an option position, or {@code null} for shares
 * @param quantity      signed: positive long, negative short; in contracts for options
 * @param multiplier    shares per contract for options, 1 for shares
 * @param avgEntryPrice per share or per option, before the multiplier
 */
public record BrokerPosition(
        String symbol,
        OccSymbol option,
        long quantity,
        int multiplier,
        BigDecimal avgEntryPrice,
        BigDecimal marketValue,
        BigDecimal costBasis) {

    public BrokerPosition {
        Objects.requireNonNull(symbol, "symbol");
        if (multiplier < 1) {
            throw new IllegalArgumentException("multiplier must be positive");
        }
    }

    public boolean isOption() {
        return option != null;
    }
}
