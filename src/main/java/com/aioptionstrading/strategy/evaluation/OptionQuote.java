package com.aioptionstrading.strategy.evaluation;

import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.market.OptionRight;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Objects;

/**
 * A point-in-time quote for one option contract. Greeks and implied volatility are optional
 * because providers differ; when missing they are modeled and flagged as modeled.
 */
public record OptionQuote(
        OccSymbol symbol,
        BigDecimal bid,
        BigDecimal ask,
        BigDecimal impliedVolatility,
        BigDecimal delta,
        BigDecimal gamma,
        BigDecimal theta,
        BigDecimal vega,
        long volume,
        long openInterest,
        int multiplier) {

    public OptionQuote {
        Objects.requireNonNull(symbol, "symbol");
        Objects.requireNonNull(bid, "bid");
        Objects.requireNonNull(ask, "ask");
        if (bid.signum() < 0 || ask.compareTo(bid) < 0) {
            throw new IllegalArgumentException("Invalid quote for " + symbol + ": bid " + bid + ", ask " + ask);
        }
        if (multiplier <= 0) {
            throw new IllegalArgumentException("Multiplier must be positive");
        }
    }

    public BigDecimal mid() {
        return bid.add(ask).divide(BigDecimal.valueOf(2), 4, RoundingMode.HALF_EVEN);
    }

    public BigDecimal spread() {
        return ask.subtract(bid);
    }

    public OptionRight right() {
        return symbol.right();
    }

    public BigDecimal strike() {
        return symbol.strike();
    }

    public LocalDate expiration() {
        return symbol.expiration();
    }

    public boolean hasGreeks() {
        return delta != null && gamma != null && theta != null && vega != null;
    }
}
