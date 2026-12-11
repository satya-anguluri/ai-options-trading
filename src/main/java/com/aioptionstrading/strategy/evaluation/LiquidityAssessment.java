package com.aioptionstrading.strategy.evaluation;

import java.util.List;

/** Liquidity of a candidate: an overall status, a 0..1 score used in ranking, and the reasons. */
public record LiquidityAssessment(Status status, double score, List<String> issues) {

    public enum Status {
        PASS,
        WARN,
        FAIL
    }

    public LiquidityAssessment {
        issues = List.copyOf(issues);
    }
}
