package com.aioptionstrading.strategy.evaluation;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Objects;

/**
 * What the ranker needs to know about the account.
 *
 * @param availableCash cash free for new positions
 * @param netDelta the portfolio's current net delta in shares for this underlying
 * @param maxAbsNetDelta largest allowed absolute net delta after the trade, or {@code null} for no limit.
 *     A trade that brings an over-limit portfolio closer to zero is allowed even if the result is
 *     still above the limit, so the ranker never blocks a hedge; the risk engine applies the same rule.
 * @param evidence historical evidence score per strategy type, 0 to 1 (from backtests or paper
 *     trading); a missing type scores 0, which halves its ranking weight rather than excluding it
 */
public record PortfolioContext(BigDecimal availableCash, BigDecimal netDelta, BigDecimal maxAbsNetDelta,
        Map<StrategyType, Double> evidence) {

    public PortfolioContext {
        Objects.requireNonNull(availableCash, "availableCash");
        Objects.requireNonNull(netDelta, "netDelta");
        evidence = Map.copyOf(evidence);
        evidence.values().forEach(v -> {
            if (v < 0 || v > 1) {
                throw new IllegalArgumentException("Evidence scores must be between 0 and 1");
            }
        });
    }

    public double evidenceFor(StrategyType type) {
        return evidence.getOrDefault(type, 0.0);
    }
}
