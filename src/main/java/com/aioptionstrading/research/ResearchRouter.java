package com.aioptionstrading.research;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Sends a request to the primary provider when its checked capabilities cover it, and otherwise to
 * the fallback. When neither can run it the outcome says why; it never makes a result up.
 */
public final class ResearchRouter {

    private final ResearchProvider primary;
    private final ResearchProvider fallback;

    public ResearchRouter(ResearchProvider primary, ResearchProvider fallback) {
        this.primary = Objects.requireNonNull(primary, "primary");
        this.fallback = Objects.requireNonNull(fallback, "fallback");
    }

    public Routed route(BacktestRequest request, String reference) {
        ResearchCapabilities primaryCaps = primary.discover();
        String primaryNo = primaryCaps.unsupportedReason(request);
        if (primaryNo == null) {
            return new Routed(primaryCaps, primary.run(request, reference));
        }
        ResearchCapabilities fallbackCaps = fallback.discover();
        String fallbackNo = fallbackCaps.unsupportedReason(request);
        if (fallbackNo == null) {
            ResearchOutcome o = fallback.run(request, reference);
            List<String> reasons = new ArrayList<>();
            reasons.add("Routed to " + fallback.name() + ": " + primaryNo);
            reasons.addAll(o.reasons());
            return new Routed(fallbackCaps,
                    new ResearchOutcome(o.status(), o.provider(), o.requestReference(), o.metrics(), o.raw(), reasons));
        }
        ResearchOutcome.Status status = primaryCaps.usable()
                ? ResearchOutcome.Status.UNSUPPORTED : ResearchOutcome.Status.UNAVAILABLE;
        return new Routed(primaryCaps, new ResearchOutcome(status, primary.name(), reference, null, null,
                List.of(primaryNo, "Fallback " + fallback.name() + ": " + fallbackNo)));
    }

    /** The outcome, with the capabilities it was judged against. */
    public record Routed(ResearchCapabilities capabilities, ResearchOutcome outcome) {
    }
}
