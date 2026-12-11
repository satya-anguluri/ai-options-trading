package com.aioptionstrading.strategy.evaluation;

import java.math.BigDecimal;

/**
 * Modeled value of one strategy unit at the evaluation date under an {@link Outlook}.
 *
 * @param expectedPnl expected P&amp;L before trading costs
 * @param pnlStandardDeviation spread of outcomes: the uncertainty around the expectation
 * @param probabilityOfProfit modeled chance that P&amp;L before costs is above zero
 * @param roundTripCost commissions and slippage to open and close
 * @param financingCost interest the net debit would have earned at the risk-free rate until the
 *     evaluation date (negative for a net credit, which earns interest instead), so that a fairly
 *     priced position shows no edge
 * @param expectedPnlAfterCosts expected P&amp;L minus round-trip and financing costs: the modeled edge
 */
public record ModeledValue(BigDecimal expectedPnl, BigDecimal pnlStandardDeviation, double probabilityOfProfit,
        BigDecimal roundTripCost, BigDecimal financingCost, BigDecimal expectedPnlAfterCosts) {
}
