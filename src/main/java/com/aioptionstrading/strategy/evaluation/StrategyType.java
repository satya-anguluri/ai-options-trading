package com.aioptionstrading.strategy.evaluation;

/**
 * Every strategy the platform can analyse. Execution eligibility is decided separately by
 * {@link StrategyRegistry}: a type can be supported for analysis and simulation while its
 * execution stays disabled.
 */
public enum StrategyType {
    LONG_CALL("Single option", MarketBias.BULLISH, VolatilityStance.LONG_VOLATILITY, false),
    LONG_PUT("Single option", MarketBias.BEARISH, VolatilityStance.LONG_VOLATILITY, false),
    BULL_CALL_SPREAD("Vertical", MarketBias.BULLISH, VolatilityStance.NEUTRAL, false),
    BEAR_PUT_SPREAD("Vertical", MarketBias.BEARISH, VolatilityStance.NEUTRAL, false),
    BULL_PUT_SPREAD("Vertical", MarketBias.BULLISH, VolatilityStance.SHORT_VOLATILITY, false),
    BEAR_CALL_SPREAD("Vertical", MarketBias.BEARISH, VolatilityStance.SHORT_VOLATILITY, false),
    LONG_CALL_BUTTERFLY("Butterfly", MarketBias.NEUTRAL, VolatilityStance.SHORT_VOLATILITY, false),
    IRON_CONDOR("Condor", MarketBias.NEUTRAL, VolatilityStance.SHORT_VOLATILITY, false),
    LONG_STRADDLE("Straddle/strangle", MarketBias.DIRECTIONLESS_MOVE, VolatilityStance.LONG_VOLATILITY, false),
    LONG_STRANGLE("Straddle/strangle", MarketBias.DIRECTIONLESS_MOVE, VolatilityStance.LONG_VOLATILITY, false),
    CALL_CALENDAR("Calendar/diagonal", MarketBias.NEUTRAL, VolatilityStance.LONG_VOLATILITY, false),
    CALL_DIAGONAL("Calendar/diagonal", MarketBias.BULLISH, VolatilityStance.LONG_VOLATILITY, false),
    LEAPS_CALL("LEAPS", MarketBias.BULLISH, VolatilityStance.LONG_VOLATILITY, false),
    POOR_MANS_COVERED_CALL("LEAPS", MarketBias.BULLISH, VolatilityStance.NEUTRAL, false),
    COVERED_CALL("Income", MarketBias.BULLISH, VolatilityStance.SHORT_VOLATILITY, false),
    CASH_SECURED_PUT("Income (wheel)", MarketBias.BULLISH, VolatilityStance.SHORT_VOLATILITY, false),
    PROTECTIVE_PUT("Hedge", MarketBias.BULLISH, VolatilityStance.LONG_VOLATILITY, false),
    COLLAR("Hedge", MarketBias.NEUTRAL, VolatilityStance.NEUTRAL, false),
    SHORT_STRADDLE("Advanced", MarketBias.NEUTRAL, VolatilityStance.SHORT_VOLATILITY, true),
    SHORT_STRANGLE("Advanced", MarketBias.NEUTRAL, VolatilityStance.SHORT_VOLATILITY, true),
    NAKED_CALL("Advanced", MarketBias.BEARISH, VolatilityStance.SHORT_VOLATILITY, true),
    CALL_RATIO_SPREAD("Advanced", MarketBias.NEUTRAL, VolatilityStance.SHORT_VOLATILITY, true);

    private final String family;
    private final MarketBias bias;
    private final VolatilityStance volatilityStance;
    private final boolean uncoveredShortOrUnboundedLoss;

    StrategyType(String family, MarketBias bias, VolatilityStance volatilityStance,
            boolean uncoveredShortOrUnboundedLoss) {
        this.family = family;
        this.bias = bias;
        this.volatilityStance = volatilityStance;
        this.uncoveredShortOrUnboundedLoss = uncoveredShortOrUnboundedLoss;
    }

    public String family() {
        return family;
    }

    public MarketBias bias() {
        return bias;
    }

    public VolatilityStance volatilityStance() {
        return volatilityStance;
    }

    /** True for strategies with uncovered short options or unlimited loss. */
    public boolean uncoveredShortOrUnboundedLoss() {
        return uncoveredShortOrUnboundedLoss;
    }
}
