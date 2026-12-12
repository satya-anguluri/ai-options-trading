package com.aioptionstrading.intelligence.research;

import java.util.List;

/**
 * Model research after grounding checks. This is context for a person and for ranking, never a
 * trade signal: pricing and risk stay deterministic.
 *
 * @param flags what the grounding checks changed or found, in plain words
 */
public record GroundedResearch(Status status, String modelId, Stance stance, double confidence, String summary,
        List<Claim> claims, List<String> missingData, List<String> invalidationConditions, List<String> flags) {

    public enum Status { GROUNDED, UNAVAILABLE, REJECTED }

    public enum Stance { BULLISH, BEARISH, NEUTRAL, NONE }

    public record Claim(String text, List<String> sources, double confidence) {
        public Claim {
            sources = List.copyOf(sources);
        }
    }

    public GroundedResearch {
        claims = List.copyOf(claims);
        missingData = List.copyOf(missingData);
        invalidationConditions = List.copyOf(invalidationConditions);
        flags = List.copyOf(flags);
    }

    public static GroundedResearch unavailable(String modelId, String why) {
        return new GroundedResearch(Status.UNAVAILABLE, modelId, Stance.NONE, 0, null, List.of(), List.of(), List.of(),
                List.of(why));
    }

    public static GroundedResearch rejected(String modelId, String why) {
        return new GroundedResearch(Status.REJECTED, modelId, Stance.NONE, 0, null, List.of(), List.of(), List.of(),
                List.of(why));
    }
}
