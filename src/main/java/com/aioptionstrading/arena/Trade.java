package com.aioptionstrading.arena;

import java.time.LocalDate;

/**
 * One closed position, or part of one, net of fees and slippage.
 *
 * @param exitReason target, partial, trail, stop, invalidated, max hold, expiry or end of data
 */
public record Trade(String instrumentKey, LocalDate opened, LocalDate closed, int contracts, double averageCost,
        double exitPrice, double fees, double netPnl, String entryReason, String exitReason) {
}
