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
     * {@link StressTester}. {@code cashPerUnit} should already include the cost of opening, as
     * {@code StrategyRanker} cash does; the cost to open and close is added to the worst-case and
     * stress losses, since both are paid on the way to that loss.
     */
    public static TradeProposal open(DecisionType action, StrategyEvaluation evaluation, int quantity,
            BigDecimal cashPerUnit, StressTester.StressResult stress, String sector, String correlationGroup) {
        BigDecimal costs = evaluation.modeledValue().roundTripCost();
        BigDecimal maxLoss = evaluation.payoff().maxLoss() == null ? null : evaluation.payoff().maxLoss().add(costs);
        return new TradeProposal(action, evaluation.candidate().underlying(), sector, correlationGroup, quantity,
                maxLoss, cashPerUnit.max(stress.assignmentCash()),
                StrategyRanker.incrementalDelta(evaluation), evaluation.greeks().vega(), stress.worstLoss().add(costs),
                evaluation.liquidity().status() != LiquidityAssessment.Status.FAIL,
                evaluation.definition().executionEligible());
    }
}
