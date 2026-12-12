package com.aioptionstrading.intelligence;

/** When in the trading day a report is produced. */
public enum IntelligencePhase {
    /** Before the open: the day's plan. */
    PRE_MARKET,
    /** During the session: what changed since the plan. */
    INTRADAY,
    /** After the close: how the plan held up. Never executable. */
    POST_MARKET
}
