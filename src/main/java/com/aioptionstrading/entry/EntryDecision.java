package com.aioptionstrading.entry;

import com.aioptionstrading.decision.DecisionType;
import com.aioptionstrading.risk.RiskVerdict;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * The entry engine's answer.
 *
 * @param kind the kind of addition, for {@link EntryAction#ADD} only
 * @param units whole units to buy, or to sell for an exit; zero otherwise
 * @param verdict the Capital Guardian's verdict behind an entry or addition, otherwise {@code null}
 */
public record EntryDecision(
        String positionId,
        EntryAction action,
        AdditionKind kind,
        int units,
        BigDecimal unitPrice,
        List<String> reasons,
        RiskVerdict verdict,
        String strategyVersion,
        String policyVersion,
        Instant quotedAt,
        Instant decidedAt) {

    public EntryDecision {
        Objects.requireNonNull(positionId, "positionId");
        Objects.requireNonNull(action, "action");
        reasons = List.copyOf(reasons);
        if (units < 0 || action.trades() != (units > 0)) {
            throw new IllegalArgumentException(action + " cannot be for " + units + " units");
        }
        if ((action == EntryAction.ADD) != (kind != null)) {
            throw new IllegalArgumentException("Only an addition has a kind");
        }
    }

    public DecisionType decisionType() {
        return action.decisionType();
    }
}
