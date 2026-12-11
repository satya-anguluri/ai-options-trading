package com.aioptionstrading.strategy.evaluation;

/** Whether a strategy benefits from implied volatility rising (long vega) or falling (short vega). */
public enum VolatilityStance {
    LONG_VOLATILITY,
    SHORT_VOLATILITY,
    NEUTRAL
}
