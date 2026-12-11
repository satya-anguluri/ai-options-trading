package com.aioptionstrading.decision;

/** Where a result came from. Reports must never mix these without labelling them. */
public enum EvidenceType {
    BACKTEST,
    PAPER,
    LIVE
}
