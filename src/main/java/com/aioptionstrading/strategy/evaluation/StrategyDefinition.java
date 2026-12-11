package com.aioptionstrading.strategy.evaluation;

import java.util.Objects;

/** A registry entry: what the platform may do with one strategy type under one registry version. */
public record StrategyDefinition(
        StrategyType type, String registryVersion, boolean analysisSupported, boolean executionEligible,
        String note) {

    public StrategyDefinition {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(registryVersion, "registryVersion");
        if (executionEligible && !analysisSupported) {
            throw new IllegalArgumentException("A strategy cannot be executable without analysis support");
        }
    }
}
