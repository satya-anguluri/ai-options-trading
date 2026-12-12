package com.aioptionstrading.recovery;

import java.math.BigDecimal;
import java.util.List;

/**
 * What the planner suggests for one position. It only ever sells; it never buys.
 *
 * @param unitsToSell whole units to sell now, possibly zero
 * @param expectedProceeds net proceeds of that sale at the current close value
 * @param recoversOutlay true when that sale would cover the remaining outlay
 * @param unitsKept whole units left afterwards
 * @param residualMaxLoss worst-case loss of what is kept, or {@code null} when unbounded
 * @param objective how the position stands against the recovery target, reported only
 */
public record RecoveryProposal(Outcome outcome, int unitsToSell, BigDecimal expectedProceeds, boolean recoversOutlay,
        int unitsKept, BigDecimal residualMaxLoss, Objective objective, List<String> reasons, String policyVersion) {

    public enum Outcome {
        /** The outlay is already back. */
        ALREADY_RECOVERED,
        /** Selling {@code unitsToSell} recovers the outlay and keeps the rest. */
        SELL_TO_RECOVER,
        /** Selling all that may be sold makes progress but does not recover the outlay. */
        PARTIAL_PROGRESS,
        /** Nothing to sell: too few units, nothing to gain from a sale, or proceeds too small. */
        NOT_FEASIBLE,
        /** Recovery cannot be judged until a sale's legs are balanced. */
        UNBALANCED
    }

    /** The recovery target, as a research objective only. */
    public enum Objective { MET, ON_TRACK, BEHIND }

    public RecoveryProposal {
        reasons = List.copyOf(reasons);
    }
}
