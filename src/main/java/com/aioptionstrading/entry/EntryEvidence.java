package com.aioptionstrading.entry;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * What is known now about the trade's thesis and market, with the time each part was produced.
 *
 * @param thesisCheckedAt when the thesis was last re-assessed from fresh evidence; averaging down
 *     needs a re-assessment after the last entry, so a lower price alone never triggers one
 * @param underlyingPrice the underlying's price, or {@code null} when unavailable; price boundaries
 *     are not judged without it
 * @param evidenceAsOf time of the oldest of the trend, news, volatility and underlying price inputs
 * @param volatilityAcceptable false when implied volatility makes buying now poor value
 * @param earningsBeforeExpiry true when an earnings date falls before expiration
 */
public record EntryEvidence(
        Instant now,
        Thesis thesis,
        Instant thesisCheckedAt,
        Trend trend,
        boolean adverseNews,
        boolean volatilityAcceptable,
        boolean earningsBeforeExpiry,
        BigDecimal underlyingPrice,
        Instant evidenceAsOf) {

    public enum Thesis { VALID, WEAKENED, INVALIDATED, UNKNOWN }

    /** The underlying's trend relative to the trade's direction. */
    public enum Trend { WITH, NEUTRAL, AGAINST }

    public EntryEvidence {
        Objects.requireNonNull(now, "now");
        thesis = thesis == null ? Thesis.UNKNOWN : thesis;
        trend = trend == null ? Trend.NEUTRAL : trend;
    }
}
