package com.aioptionstrading.exit;

import com.aioptionstrading.decision.DecisionType;
import com.aioptionstrading.risk.RiskVerdict;
import com.aioptionstrading.strategy.evaluation.TransformationValidator;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * The engine's answer for one position.
 *
 * <p>{@link #key()} names the position, action, units and quote; the stored record adds an attempt
 * number, so a retry after a cancel is a new record while an open exit blocks any other.
 *
 * @param units whole units to sell; zero for {@link ExitAction#HOLD} and {@link ExitAction#DEFER},
 *     all units for an exit, roll or transformation
 * @param gainPerUnit gain per unit on the quote behind the decision
 * @param trailingStopGain gain per unit at which trailing protection would close the position, or
 *     {@code null} when it is not active
 * @param nextState what to remember for the next evaluation
 * @param plan the checked steps of a roll or transformation, otherwise {@code null}
 * @param verdict the Capital Guardian's verdict on a roll or transformation, otherwise {@code null}
 * @param replacement the roll or transformation that was checked, otherwise {@code null}
 */
public record ExitDecision(
        String positionId,
        ExitAction action,
        int units,
        BigDecimal gainPerUnit,
        BigDecimal trailingStopGain,
        List<String> reasons,
        ExitState nextState,
        TransformationValidator.Plan plan,
        RiskVerdict verdict,
        RollCandidate replacement,
        String policyVersion,
        Instant quotedAt,
        Instant decidedAt) {

    public ExitDecision {
        Objects.requireNonNull(positionId, "positionId");
        Objects.requireNonNull(action, "action");
        reasons = List.copyOf(reasons);
        if (units < 0 || (action.trades() && units == 0) || (!action.trades() && units != 0)) {
            throw new IllegalArgumentException(action + " cannot be for " + units + " units");
        }
    }

    public DecisionType decisionType() {
        return action.decisionType();
    }

    public String key() {
        return positionId + "|" + action + "|" + units + "|" + quotedAt.toEpochMilli();
    }
}
