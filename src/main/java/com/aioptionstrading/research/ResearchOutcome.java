package com.aioptionstrading.research;

import java.util.List;
import java.util.Objects;

/**
 * What came back from a research request.
 *
 * @param requestReference the reference sent with the request, for matching it in the provider's logs
 * @param metrics normalized results; only set when {@code status} is {@code COMPLETED}
 * @param raw the provider's own result text, kept for audit; never parsed into numbers it did not give
 */
public record ResearchOutcome(Status status, String provider, String requestReference, BacktestMetrics metrics,
        String raw, List<String> reasons) {

    public enum Status {
        /** The provider ran it and returned results. */
        COMPLETED,
        /** The provider cannot run this kind of request. */
        UNSUPPORTED,
        /** No provider could run it now: disabled, out of quota or unreachable. */
        UNAVAILABLE,
        /** The provider tried and reported an error, or returned something unreadable. */
        FAILED,
        /**
         * The provider accepted the run but has not reported it finished, for example a queued
         * backtest. It carries no figures; the raw reply is kept.
         */
        PENDING
    }

    public ResearchOutcome {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(provider, "provider");
        reasons = List.copyOf(reasons);
        metrics = metrics == null ? BacktestMetrics.none() : metrics;
        if (status != Status.COMPLETED && !metrics.empty()) {
            throw new IllegalArgumentException("Only a completed run carries results");
        }
    }

    public static ResearchOutcome of(Status status, String provider, String reference, String reason) {
        return new ResearchOutcome(status, provider, reference, null, null, List.of(reason));
    }
}
