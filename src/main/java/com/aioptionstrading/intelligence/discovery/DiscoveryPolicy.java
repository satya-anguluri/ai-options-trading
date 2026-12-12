package com.aioptionstrading.intelligence.discovery;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Objects;

/**
 * The liquidity floors and weights used to rank the universe. Floors exclude; weights only order
 * what is left. Weights must add up to 1.
 */
public record DiscoveryPolicy(String version, long minShareVolume, long minOptionVolume, long minOpenInterest,
        BigDecimal maxSpreadPct, Duration maxAge, int maxResults, double volumeWeight, double openInterestWeight,
        double spreadWeight, double activityWeight) {

    public DiscoveryPolicy {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(maxSpreadPct, "maxSpreadPct");
        Objects.requireNonNull(maxAge, "maxAge");
        if (maxResults < 1) {
            throw new IllegalArgumentException("maxResults must be positive");
        }
        double sum = volumeWeight + openInterestWeight + spreadWeight + activityWeight;
        if (volumeWeight < 0 || openInterestWeight < 0 || spreadWeight < 0 || activityWeight < 0
                || Math.abs(sum - 1.0) > 1e-9) {
            throw new IllegalArgumentException("Weights must be non-negative and add up to 1");
        }
    }

    public static DiscoveryPolicy defaults() {
        return new DiscoveryPolicy("discovery-v1", 1_000_000, 10_000, 50_000, new BigDecimal("0.10"),
                Duration.ofDays(4), 25, 0.30, 0.30, 0.25, 0.15);
    }
}
