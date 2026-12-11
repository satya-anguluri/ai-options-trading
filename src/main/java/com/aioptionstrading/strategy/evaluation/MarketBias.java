package com.aioptionstrading.strategy.evaluation;

/** The directional view a strategy expresses. */
public enum MarketBias {
    BULLISH,
    BEARISH,
    NEUTRAL,
    /** Profits from a large move either way. */
    DIRECTIONLESS_MOVE
}
