package com.aioptionstrading.audit;

/** What a piece of evidence is about. */
public enum EvidenceKind {
    DATA_SNAPSHOT,
    PROMPT,
    MODEL_VERSION,
    STRATEGY_VERSION,
    POLICY_VERSION,
    APPROVAL,
    RISK_DECISION,
    GOVERNANCE_DECISION,
    BROKER_REQUEST,
    BROKER_RESPONSE,
    FILL,
    /** A later entry that corrects an earlier one; the earlier one stays as it was. */
    CORRECTION
}
