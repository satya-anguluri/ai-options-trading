package com.aioptionstrading.risk;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Borrowing in the account, as the broker reports it. Margin is separate from options buying power
 * and is never inferred from it.
 *
 * @param enabled whether the operator has turned margin borrowing on for this account
 * @param borrowed cash currently borrowed, zero when none
 * @param annualRate the broker's current annual interest rate on that loan, as a fraction
 * @param maintenanceRequirement equity the broker requires to keep the loan
 * @param marginEquity equity the broker counts toward that requirement
 */
public record MarginUsage(boolean enabled, BigDecimal borrowed, BigDecimal annualRate,
        BigDecimal maintenanceRequirement, BigDecimal marginEquity) {

    public MarginUsage {
        Objects.requireNonNull(borrowed, "borrowed");
        Objects.requireNonNull(annualRate, "annualRate");
        Objects.requireNonNull(maintenanceRequirement, "maintenanceRequirement");
        Objects.requireNonNull(marginEquity, "marginEquity");
        if (borrowed.signum() < 0 || annualRate.signum() < 0 || maintenanceRequirement.signum() < 0) {
            throw new IllegalArgumentException("Borrowing figures must not be negative");
        }
    }

    /** A cash account: margin off and nothing borrowed. */
    public static MarginUsage none() {
        return new MarginUsage(false, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
    }

    /** Interest one day of the current loan costs, on a 360-day year as US brokers usually charge. */
    public BigDecimal dailyInterest() {
        return borrowed.multiply(annualRate).divide(BigDecimal.valueOf(360), 2, java.math.RoundingMode.HALF_UP);
    }

    /** Equity above the maintenance requirement, as a fraction of the requirement; {@code null} with no requirement. */
    public BigDecimal maintenanceCushion() {
        if (maintenanceRequirement.signum() == 0) {
            return null;
        }
        return marginEquity.subtract(maintenanceRequirement).divide(maintenanceRequirement, 6,
                java.math.RoundingMode.HALF_UP);
    }
}
