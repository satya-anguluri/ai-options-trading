package com.aioptionstrading.entry;

import java.time.Duration;
import java.util.Objects;

/**
 * How fresh inputs must be for the {@link AdaptiveEntryEngine} to act.
 *
 * @param maxQuoteAge older quotes give no entry and no addition
 * @param maxEvidenceAge older trend, news and volatility evidence gives no entry and no addition
 * @param maxThesisAge an older thesis assessment gives no entry and no addition
 */
public record EntryPolicy(String version, Duration maxQuoteAge, Duration maxEvidenceAge, Duration maxThesisAge) {

    public EntryPolicy {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(maxQuoteAge, "maxQuoteAge");
        Objects.requireNonNull(maxEvidenceAge, "maxEvidenceAge");
        Objects.requireNonNull(maxThesisAge, "maxThesisAge");
    }

    public static EntryPolicy defaults() {
        return new EntryPolicy("entry-v1", Duration.ofMinutes(2), Duration.ofMinutes(30), Duration.ofHours(4));
    }
}
