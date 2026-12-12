package com.aioptionstrading.reporting;

import com.aioptionstrading.decision.EvidenceType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Where a portfolio stands right now, for the dashboard.
 *
 * @param realizedPnl       profit or loss already taken, commissions included, from closed trades and
 *                          from partial sales of open ones
 * @param recoveredCapital  cash already returned from open positions by partial sales, up to their cost
 * @param residualRisk      what open positions could still lose: their cost less what has been recovered
 * @param proposals         suggestions about reinvesting or withdrawing gains; never acted on automatically
 * @param objective         the daily research objective and today's progress toward it, or null
 */
public record PortfolioView(String portfolio, EvidenceType label, Instant asOf, BigDecimal startingCash,
        BigDecimal equity, BigDecimal cash, List<PositionLine> positions, List<OrderLine> pendingOrders,
        BigDecimal realizedPnl, BigDecimal unrealizedPnl, BigDecimal recoveredCapital, BigDecimal residualRisk,
        List<String> proposals, ObjectiveProgress objective) {

    public PortfolioView {
        positions = List.copyOf(positions);
        pendingOrders = List.copyOf(pendingOrders);
        proposals = List.copyOf(proposals);
    }

    /**
     * @param avgCost per share, from the broker
     * @param mark    per share, the broker's market value divided out
     */
    public record PositionLine(String symbol, long quantity, BigDecimal avgCost, BigDecimal mark,
            BigDecimal unrealizedPnl, BigDecimal recovered, BigDecimal residualRisk) {
    }

    public record OrderLine(String clientOrderId, String symbol, int quantity, int filledQuantity, BigDecimal limitPrice,
            String status) {
    }

    /**
     * A research objective, such as a daily profit ambition. It is shown so results can be judged
     * against it; it never makes the engine trade, and it is not a promise of returns.
     */
    public record ObjectiveProgress(BigDecimal dailyAmbition, BigDecimal today, String disclaimer) {
    }
}
