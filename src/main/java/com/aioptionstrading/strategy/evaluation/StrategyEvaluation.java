package com.aioptionstrading.strategy.evaluation;

import java.math.BigDecimal;
import java.util.List;

/**
 * Everything known about one candidate, per strategy unit, with the assumptions behind the
 * numbers. {@code capitalRequired} is the cash or collateral needed to hold it, or {@code null}
 * when loss is unbounded (margin would be needed and is not modeled).
 */
public record StrategyEvaluation(
        Candidate candidate,
        StrategyDefinition definition,
        PayoffProfile payoff,
        BigDecimal capitalRequired,
        PositionGreeks greeks,
        LiquidityAssessment liquidity,
        ModeledValue modeledValue,
        List<String> assumptions) {

    public StrategyEvaluation {
        assumptions = List.copyOf(assumptions);
    }

    public StrategyType type() {
        return candidate.type();
    }
}
