package com.aioptionstrading.research;

import java.time.Clock;

/**
 * The default fallback when no quantitative engine is plugged in: it says so instead of producing a
 * number.
 */
public final class UnavailableFallback implements ResearchProvider {

    public static final String NAME = "none";
    private final Clock clock;

    public UnavailableFallback(Clock clock) {
        this.clock = clock;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public ResearchCapabilities discover() {
        return ResearchCapabilities.unavailable(NAME, clock.instant(), "no fallback engine is configured");
    }

    @Override
    public ResearchOutcome run(BacktestRequest request, String requestReference) {
        return ResearchOutcome.of(ResearchOutcome.Status.UNAVAILABLE, NAME, requestReference,
                "No fallback engine is configured, so no result was produced");
    }
}
