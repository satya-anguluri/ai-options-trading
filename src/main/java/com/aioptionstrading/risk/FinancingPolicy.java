package com.aioptionstrading.risk;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Limits on borrowing, for accounts where margin is separately turned on.
 *
 * @param maxBorrowedFraction largest loan as a share of equity
 * @param maxAnnualRate highest interest rate worth paying
 * @param minMaintenanceCushion smallest equity margin over the maintenance requirement, as a share
 *     of the requirement, before new risk stops
 */
public record FinancingPolicy(String version, BigDecimal maxBorrowedFraction, BigDecimal maxAnnualRate,
        BigDecimal minMaintenanceCushion) {

    public FinancingPolicy {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(maxBorrowedFraction, "maxBorrowedFraction");
        Objects.requireNonNull(maxAnnualRate, "maxAnnualRate");
        Objects.requireNonNull(minMaintenanceCushion, "minMaintenanceCushion");
    }

    public static FinancingPolicy defaults() {
        return new FinancingPolicy("financing-2026.12.0", new BigDecimal("0.25"), new BigDecimal("0.10"),
                new BigDecimal("0.30"));
    }
}
