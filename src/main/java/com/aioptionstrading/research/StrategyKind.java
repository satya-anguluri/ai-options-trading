package com.aioptionstrading.research;

/**
 * Strategy families a research request can ask about. A provider supports a family only when the
 * operator has verified it; nothing is assumed from the name.
 */
public enum StrategyKind {
    LONG_CALL,
    LONG_PUT,
    SHORT_PUT,
    COVERED_CALL,
    VERTICAL_SPREAD,
    IRON_CONDOR,
    IRON_BUTTERFLY,
    STRANGLE,
    STRADDLE,
    CALENDAR,
    DIAGONAL,
    BUTTERFLY,
    /** Turning one held structure into another (rolls, conversions); treated as advanced. */
    TRANSFORMATION,
    /** Anything described only by custom legs and rules. */
    CUSTOM
}
