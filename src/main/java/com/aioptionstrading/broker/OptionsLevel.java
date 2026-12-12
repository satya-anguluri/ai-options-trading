package com.aioptionstrading.broker;

/**
 * Options permission levels. These follow the levels Alpaca documents; another broker maps its own
 * permissions onto them.
 */
public enum OptionsLevel {
    /** Options trading disabled. */
    NONE,
    /** Sell covered calls and cash-secured puts, and close positions. */
    COVERED,
    /** Level 1, plus buying calls and puts. */
    LONG,
    /** Level 2, plus spreads and other multi-leg strategies. */
    SPREADS;

    public static OptionsLevel fromLevel(int level) {
        return switch (level) {
            case 0 -> NONE;
            case 1 -> COVERED;
            case 2 -> LONG;
            case 3 -> SPREADS;
            default -> throw new IllegalArgumentException("Unknown options level: " + level);
        };
    }

    public boolean allows(OptionsLevel needed) {
        return compareTo(needed) >= 0;
    }
}
