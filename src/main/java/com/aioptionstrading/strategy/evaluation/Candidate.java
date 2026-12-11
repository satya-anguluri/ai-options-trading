package com.aioptionstrading.strategy.evaluation;

import java.util.List;
import java.util.Objects;

/**
 * A concrete, priced strategy proposal for one underlying, per one unit.
 *
 * @param usesHeldShares true when the stock leg is shares the account already holds (covered call,
 *     protective put, collar), so the shares need no new cash
 */
public record Candidate(StrategyType type, String underlying, List<Leg> legs, String description,
        boolean usesHeldShares) {

    public Candidate {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(underlying, "underlying");
        legs = List.copyOf(legs);
        if (legs.isEmpty()) {
            throw new IllegalArgumentException("A candidate needs at least one leg");
        }
    }

    public Candidate(StrategyType type, String underlying, List<Leg> legs, String description) {
        this(type, underlying, legs, description, false);
    }
}
