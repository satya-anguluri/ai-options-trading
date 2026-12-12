package com.aioptionstrading.arena;

/** How a position is closed. Every style also has the stop, the holding limit and the expiry exit. */
public enum ExitStyle {
    /** All at the profit target. */
    FIXED,
    /** All when the price falls back by the trail from its best, once it has reached the target. */
    TRAILING,
    /** Half at the first target, the rest at twice the target. */
    PARTIAL,
    /** All when the strategy says its idea no longer holds. */
    ADAPTIVE
}
