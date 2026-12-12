package com.aioptionstrading.intelligence;

import java.time.Duration;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * How fresh and complete evidence must be before a ticker's brief may feed candidate generation.
 * A brief that fails these checks is still produced, for research, but is marked not executable.
 *
 * @param version recorded with every report so a past report can be explained
 * @param sessionQuoteMaxAge the oldest price allowed while the market is open
 * @param offHoursQuoteMaxAge the oldest price allowed before the open, which spans the overnight gap
 * @param ivMaxAge the oldest IV term structure, which the provider publishes once a day
 * @param required the evidence a ticker must have, fresh, to be executable
 */
public record IntelligencePolicy(String version, Duration sessionQuoteMaxAge, Duration offHoursQuoteMaxAge,
        Duration ivMaxAge, Set<EvidenceItem.Category> required) {

    public IntelligencePolicy {
        Objects.requireNonNull(version, "version");
        for (Duration d : new Duration[] {sessionQuoteMaxAge, offHoursQuoteMaxAge, ivMaxAge}) {
            if (d == null || d.isNegative() || d.isZero()) {
                throw new IllegalArgumentException("Freshness limits must be positive");
            }
        }
        required = Set.copyOf(required);
    }

    public static IntelligencePolicy defaults() {
        return new IntelligencePolicy("intelligence-v1", Duration.ofMinutes(15), Duration.ofHours(18),
                Duration.ofDays(4), EnumSet.of(EvidenceItem.Category.QUOTE, EvidenceItem.Category.IV));
    }

    /** The oldest a required item may be in this phase, or {@code null} when age does not matter. */
    public Duration maxAge(EvidenceItem.Category category, IntelligencePhase phase) {
        return switch (category) {
            case QUOTE -> phase == IntelligencePhase.INTRADAY ? sessionQuoteMaxAge : offHoursQuoteMaxAge;
            case IV -> ivMaxAge;
            default -> null;
        };
    }
}
