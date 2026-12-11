package com.aioptionstrading.strategy.evaluation;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Model inputs used when a value has to be modeled rather than read from a quote: the valuation
 * date, risk-free rate, dividend yield, and the volatility used for a leg whose quote has none.
 * These are recorded with every evaluation so it can be replayed.
 */
public record PricingAssumptions(LocalDate valuationDate, double riskFreeRate, double dividendYield,
        double fallbackVolatility) {

    public PricingAssumptions {
        Objects.requireNonNull(valuationDate, "valuationDate");
        if (fallbackVolatility <= 0) {
            throw new IllegalArgumentException("Fallback volatility must be positive");
        }
    }

    public static PricingAssumptions of(LocalDate valuationDate) {
        return new PricingAssumptions(valuationDate, 0.04, 0.0, 0.30);
    }
}
