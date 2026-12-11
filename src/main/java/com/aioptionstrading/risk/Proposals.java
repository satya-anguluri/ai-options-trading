package com.aioptionstrading.risk;

import com.aioptionstrading.decision.DecisionType;
import com.aioptionstrading.strategy.evaluation.LiquidityAssessment;
import com.aioptionstrading.strategy.evaluation.StrategyEvaluation;
import com.aioptionstrading.strategy.evaluation.StrategyRanker;
import java.math.BigDecimal;

/** Builds guardian proposals from strategy evaluations. */
public final class Proposals {

    private Proposals() {
    }

    /**
     * A proposal to open {@code quantity} units of an evaluated strategy. {@code cashPerUnit} is the
     * new cash it needs (shares already held count as paid for), and its delta leaves out held shares,
     * which are already in the portfolio's delta; the stress loss comes from
     * {@link StressTester}.
     */
    public static TradeProposal open(DecisionType action, StrategyEvaluation evaluation, int quantity,
            BigDecimal cashPerUnit, StressTester.StressResult stress, String sector, String correlationGroup) {
        return new TradeProposal(action, evaluation.candidate().underlying(), sector, correlationGroup, quantity,
                evaluation.payoff().maxLoss(), cashPerUnit.max(stress.assignmentCash()),
                StrategyRanker.incrementalDelta(evaluation), evaluation.greeks().vega(), stress.worstLoss(),
                evaluation.liquidity().status() != LiquidityAssessment.Status.FAIL,
                evaluation.definition().executionEligible());
    }
}
