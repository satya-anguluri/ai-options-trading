package com.aioptionstrading.exit;

import com.aioptionstrading.decision.DecisionType;

/** What the exit engine proposes, and the decision type each one is checked and recorded as. */
public enum ExitAction {
    /** Keep the position; trailing protection may be in place. */
    HOLD(DecisionType.HOLD),
    /** No decision: quotes are stale or an exit order is already working. */
    DEFER(DecisionType.HOLD),
    PARTIAL_SALE(DecisionType.REDUCE),
    PROFIT_EXIT(DecisionType.EXIT),
    TRAILING_EXIT(DecisionType.EXIT),
    LOSS_EXIT(DecisionType.EXIT),
    THESIS_EXIT(DecisionType.EXIT),
    EXPIRY_EXIT(DecisionType.EXIT),
    ASSIGNMENT_EXIT(DecisionType.EXIT),
    ROLL(DecisionType.ROLL),
    TRANSFORM(DecisionType.ROLL);

    private final DecisionType decisionType;

    ExitAction(DecisionType decisionType) {
        this.decisionType = decisionType;
    }

    public DecisionType decisionType() {
        return decisionType;
    }

    /** True when the action needs an order. */
    public boolean trades() {
        return this != HOLD && this != DEFER;
    }
}
