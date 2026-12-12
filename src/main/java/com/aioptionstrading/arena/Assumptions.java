package com.aioptionstrading.arena;

/**
 * Cost and fill assumptions, applied the same way to every contestant.
 *
 * @param feePerContract commission and exchange fees per contract per side
 * @param slippage fraction of the price lost on each fill, on top of paying the ask or hitting the bid
 * @param monthlyOperatingCost data subscriptions, cloud and AI, spread evenly over calendar days
 * @param riskPerTrade fraction of sizing capital put into one position's full size
 * @param maxPositions most open positions at once
 * @param profitTarget gain from average cost that triggers a target exit (0.5 = +50%)
 * @param stopLoss loss from average cost that triggers the stop (0.5 = -50%)
 * @param trail fall from the best price that triggers a trailing exit
 * @param addTrigger move that triggers the second half of an averaging entry
 * @param maxHoldDays longest a position is held
 * @param exitDaysBeforeExpiry close positions this many days before expiry
 */
public record Assumptions(double feePerContract, double slippage, double monthlyOperatingCost, double riskPerTrade,
        int maxPositions, double profitTarget, double stopLoss, double trail, double addTrigger, int maxHoldDays,
        int exitDaysBeforeExpiry) {

    public Assumptions {
        if (feePerContract < 0 || slippage < 0 || slippage >= 0.5 || monthlyOperatingCost < 0 || riskPerTrade <= 0
                || riskPerTrade > 1 || maxPositions < 1 || profitTarget <= 0 || stopLoss <= 0 || stopLoss > 1
                || trail <= 0 || trail >= 1 || addTrigger <= 0 || addTrigger >= 1 || maxHoldDays < 1
                || exitDaysBeforeExpiry < 0) {
            throw new IllegalArgumentException("Assumptions out of range");
        }
    }

    /** $0.65 a contract, 1% slippage, $250 a month for data, cloud and AI, 10% of capital per idea. */
    public static Assumptions defaults() {
        return new Assumptions(0.65, 0.01, 250, 0.10, 3, 0.5, 0.5, 0.25, 0.2, 30, 5);
    }
}
