package com.aioptionstrading.exit;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Objects;

/**
 * Thresholds for the {@link AdaptiveExitEngine}. Gains and losses are fractions of the position's
 * risk base: its worst-case loss when bounded, otherwise what was paid to open it. Profit capture is
 * a fraction of the most the position can make, when that is bounded.
 *
 * @param version recorded with every decision
 * @param maxQuoteAge older quotes give no decision at all
 * @param maxEvidenceAge older thesis, trend or news evidence only allows mechanical exits
 * @param stopLoss loss that closes the position
 * @param weakenedStopLoss tighter loss limit while the thesis is weakened
 * @param profitTarget profit capture that normally closes a position with bounded profit
 * @param fullCapture profit capture that closes it even when it could run, since little is left
 * @param trailingActivation gain at which trailing protection starts
 * @param trailingGiveback share of the best gain given back before the trailing exit, while the
 *     trend and thesis support the trade
 * @param tightGiveback share given back once they no longer do
 * @param partialAt gain at which part of a multi-unit position is sold
 * @param partialFraction share of units sold then, rounded down to whole units, leaving at least one
 * @param minDaysToExpiry at or below this many days a position is closed or rolled
 * @param assignmentExtrinsic a short leg in the money with less time value per share than this is
 *     at risk of early assignment
 * @param minEdgeSample historical evidence from fewer trades than this is ignored
 */
public record ExitPolicy(
        String version,
        Duration maxQuoteAge,
        Duration maxEvidenceAge,
        BigDecimal stopLoss,
        BigDecimal weakenedStopLoss,
        BigDecimal profitTarget,
        BigDecimal fullCapture,
        BigDecimal trailingActivation,
        BigDecimal trailingGiveback,
        BigDecimal tightGiveback,
        BigDecimal partialAt,
        BigDecimal partialFraction,
        int minDaysToExpiry,
        BigDecimal assignmentExtrinsic,
        int minEdgeSample) {

    public ExitPolicy {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(maxQuoteAge, "maxQuoteAge");
        Objects.requireNonNull(maxEvidenceAge, "maxEvidenceAge");
        between(stopLoss, "stopLoss", false);
        between(weakenedStopLoss, "weakenedStopLoss", false);
        if (weakenedStopLoss.compareTo(stopLoss) > 0) {
            throw new IllegalArgumentException("weakenedStopLoss must not be looser than stopLoss");
        }
        between(profitTarget, "profitTarget", false);
        between(fullCapture, "fullCapture", false);
        if (fullCapture.compareTo(profitTarget) < 0) {
            throw new IllegalArgumentException("fullCapture must be at least profitTarget");
        }
        positive(trailingActivation, "trailingActivation");
        between(trailingGiveback, "trailingGiveback", true);
        between(tightGiveback, "tightGiveback", true);
        if (tightGiveback.compareTo(trailingGiveback) > 0) {
            throw new IllegalArgumentException("tightGiveback must not be looser than trailingGiveback");
        }
        positive(partialAt, "partialAt");
        between(partialFraction, "partialFraction", true);
        if (minDaysToExpiry < 0 || minEdgeSample < 0) {
            throw new IllegalArgumentException("Day and sample counts must not be negative");
        }
        Objects.requireNonNull(assignmentExtrinsic, "assignmentExtrinsic");
        if (maxQuoteAge.isNegative() || maxEvidenceAge.isNegative()) {
            throw new IllegalArgumentException("Ages must not be negative");
        }
    }

    /** Defaults: half the risk lost closes, half the profit taken unless the trade can run. */
    public static ExitPolicy defaults() {
        return new ExitPolicy("exit-v1", Duration.ofMinutes(2), Duration.ofMinutes(30),
                new BigDecimal("0.50"), new BigDecimal("0.30"),
                new BigDecimal("0.50"), new BigDecimal("0.80"),
                new BigDecimal("0.30"), new BigDecimal("0.35"), new BigDecimal("0.15"),
                new BigDecimal("0.50"), new BigDecimal("0.50"),
                5, new BigDecimal("0.10"), 30);
    }

    private static void between(BigDecimal value, String name, boolean excludeOne) {
        Objects.requireNonNull(value, name);
        if (value.signum() <= 0 || value.compareTo(BigDecimal.ONE) > 0
                || (excludeOne && value.compareTo(BigDecimal.ONE) == 0)) {
            throw new IllegalArgumentException(name + " must be above 0 and " + (excludeOne ? "below" : "at most")
                    + " 1");
        }
    }

    private static void positive(BigDecimal value, String name) {
        Objects.requireNonNull(value, name);
        if (value.signum() <= 0) {
            throw new IllegalArgumentException(name + " must be positive");
        }
    }
}
