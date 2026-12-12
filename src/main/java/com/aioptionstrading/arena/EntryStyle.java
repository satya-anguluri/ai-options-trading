package com.aioptionstrading.arena;

/** How a position is built. */
public enum EntryStyle {
    /** The full size at once. */
    SINGLE,
    /** A third a day over three days, while the idea still stands. */
    STAGED,
    /** Half now, half if the price falls by the add trigger. */
    AVERAGE_DOWN,
    /** Half now, half if the price rises by the add trigger. */
    AVERAGE_UP,
    /** The full size scaled by the strategy's confidence. */
    ADAPTIVE
}
