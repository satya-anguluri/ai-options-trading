package com.aioptionstrading.recovery;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * How free cash is split between reinvesting and taking out.
 *
 * @param withdrawShare share of free cash proposed for withdrawal, from 0 to 1
 * @param profitOnly when true, only profit may be withdrawn and contributed capital stays in
 * @param minimumWithdrawal proposals smaller than this are not made
 */
public record WithdrawalPolicy(String version, BigDecimal withdrawShare, boolean profitOnly,
        BigDecimal minimumWithdrawal) {

    public WithdrawalPolicy {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(withdrawShare, "withdrawShare");
        Objects.requireNonNull(minimumWithdrawal, "minimumWithdrawal");
        if (withdrawShare.signum() < 0 || withdrawShare.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("withdrawShare must be between 0 and 1");
        }
        if (minimumWithdrawal.signum() < 0) {
            throw new IllegalArgumentException("minimumWithdrawal must not be negative");
        }
    }

    public static WithdrawalPolicy defaults() {
        return new WithdrawalPolicy("withdrawal-v1", new BigDecimal("0.50"), true, new BigDecimal("100"));
    }
}
