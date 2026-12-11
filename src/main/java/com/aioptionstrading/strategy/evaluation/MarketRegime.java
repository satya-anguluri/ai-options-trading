package com.aioptionstrading.strategy.evaluation;

import java.util.Objects;

/** The current read of direction and volatility for one underlying, used to judge strategy fit. */
public record MarketRegime(Direction direction, Volatility volatility) {

    public enum Direction { BULLISH, BEARISH, NEUTRAL, UNCLEAR }

    public enum Volatility { HIGH, NORMAL, LOW }

    public MarketRegime {
        Objects.requireNonNull(direction, "direction");
        Objects.requireNonNull(volatility, "volatility");
    }

    /**
     * How well a strategy fits this regime, from 0 (conflicts: must not be chosen) to 1. A
     * bullish strategy in a bearish market, or the reverse, conflicts. Buying volatility when it
     * is high, or selling it when it is low, is allowed but scored down.
     */
    public double fit(StrategyType type) {
        double direction = switch (type.bias()) {
            case BULLISH -> switch (this.direction) {
                case BULLISH -> 1.0;
                case NEUTRAL -> 0.6;
                case UNCLEAR -> 0.5;
                case BEARISH -> 0.0;
            };
            case BEARISH -> switch (this.direction) {
                case BEARISH -> 1.0;
                case NEUTRAL -> 0.6;
                case UNCLEAR -> 0.5;
                case BULLISH -> 0.0;
            };
            case NEUTRAL -> switch (this.direction) {
                case NEUTRAL -> 1.0;
                case UNCLEAR -> 0.7;
                case BULLISH, BEARISH -> 0.6;
            };
            case DIRECTIONLESS_MOVE -> switch (this.direction) {
                case UNCLEAR -> 1.0;
                case BULLISH, BEARISH -> 0.8;
                case NEUTRAL -> 0.5;
            };
        };
        boolean mismatch = (type.volatilityStance() == VolatilityStance.LONG_VOLATILITY && volatility == Volatility.HIGH)
                || (type.volatilityStance() == VolatilityStance.SHORT_VOLATILITY && volatility == Volatility.LOW);
        return direction * (mismatch ? 0.7 : 1.0);
    }
}
