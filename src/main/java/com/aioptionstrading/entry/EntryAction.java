package com.aioptionstrading.entry;

import com.aioptionstrading.decision.DecisionType;

/** What the entry engine proposes. */
public enum EntryAction {
    ENTER(DecisionType.ENTER),
    ADD(DecisionType.ADD),
    HOLD(DecisionType.HOLD),
    EXIT(DecisionType.EXIT),
    NO_TRADE(DecisionType.NO_TRADE);

    private final DecisionType decisionType;

    EntryAction(DecisionType decisionType) {
        this.decisionType = decisionType;
    }

    public DecisionType decisionType() {
        return decisionType;
    }

    public boolean trades() {
        return this == ENTER || this == ADD || this == EXIT;
    }
}
