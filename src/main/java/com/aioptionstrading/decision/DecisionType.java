package com.aioptionstrading.decision;

/** What a decision proposes. {@link #NO_TRADE} and {@link #HOLD} are first-class outcomes. */
public enum DecisionType {
    ENTER,
    ADD,
    REDUCE,
    EXIT,
    ROLL,
    HOLD,
    NO_TRADE
}
