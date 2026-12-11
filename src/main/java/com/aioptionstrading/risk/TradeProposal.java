package com.aioptionstrading.risk;

import com.aioptionstrading.decision.DecisionType;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * A request to change risk, with everything the guardian needs per strategy unit. A
 * transformation is checked as a complete new position ({@link DecisionType#ROLL}), not as the
 * difference from what is held.
 *
 * @param maxLossPerUnit worst-case loss of one unit, or {@code null} when unbounded
 * @param cashPerUnit new cash or collateral one unit needs
 * @param stressLossPerUnit loss of one unit in the worst stress scenario
 * @param liquidityAcceptable false when the strategy failed liquidity checks
 * @param executionEligible whether the strategy registry allows executing this strategy
 * @param positionId the open position an {@link DecisionType#ADD} adds to, matched against
 *     {@link Exposure#positionId()}; {@code null} for other actions
 */
public record TradeProposal(
        DecisionType action,
        String underlying,
        String sector,
        String correlationGroup,
        int quantity,
        BigDecimal maxLossPerUnit,
        BigDecimal cashPerUnit,
        BigDecimal deltaPerUnit,
        BigDecimal vegaPerUnit,
        BigDecimal stressLossPerUnit,
        boolean liquidityAcceptable,
        boolean executionEligible,
        String positionId) {

    public TradeProposal {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(underlying, "underlying");
        Objects.requireNonNull(cashPerUnit, "cashPerUnit");
        Objects.requireNonNull(deltaPerUnit, "deltaPerUnit");
        Objects.requireNonNull(vegaPerUnit, "vegaPerUnit");
        Objects.requireNonNull(stressLossPerUnit, "stressLossPerUnit");
        if (quantity <= 0) {
            throw new IllegalArgumentException("Quantity must be positive");
        }
        if (action == DecisionType.HOLD || action == DecisionType.NO_TRADE) {
            throw new IllegalArgumentException(action + " is not a trade");
        }
    }

    /** A proposal that does not name a position. */
    public TradeProposal(DecisionType action, String underlying, String sector, String correlationGroup,
            int quantity, BigDecimal maxLossPerUnit, BigDecimal cashPerUnit, BigDecimal deltaPerUnit,
            BigDecimal vegaPerUnit, BigDecimal stressLossPerUnit, boolean liquidityAcceptable,
            boolean executionEligible) {
        this(action, underlying, sector, correlationGroup, quantity, maxLossPerUnit, cashPerUnit, deltaPerUnit,
                vegaPerUnit, stressLossPerUnit, liquidityAcceptable, executionEligible, null);
    }

    /** Exits and reductions take risk off; everything else adds or replaces it. */
    public boolean reducesRisk() {
        return action == DecisionType.EXIT || action == DecisionType.REDUCE;
    }
}
