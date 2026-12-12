package com.aioptionstrading.governance;

import com.aioptionstrading.decision.DecisionType;
import java.util.Objects;

/**
 * A decision put to governance before it may proceed.
 *
 * @param subjectRef the decision's own reference, for linking the audit trail
 * @param riskStatus the Capital Guardian's verdict on it
 * @param policyVersion the risk policy that produced that verdict
 * @param summary one line on what is proposed, with no secrets or account numbers
 */
public record GovernanceRequest(long accountId, String subjectRef, DecisionType action, String underlying,
        String riskStatus, String policyVersion, String summary) {

    public GovernanceRequest {
        Objects.requireNonNull(subjectRef, "subjectRef");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(summary, "summary");
    }

    /** Exits and reductions only take risk off, so governance trouble never blocks them. */
    public boolean reducesRisk() {
        return action == DecisionType.EXIT || action == DecisionType.REDUCE;
    }
}
