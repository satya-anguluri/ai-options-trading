package com.aioptionstrading.risk;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Objects;

/**
 * Versioned risk limits. Fractions are of current equity. Every verdict records the version of the
 * policy that produced it, and a change to any limit is a new version.
 *
 * @param maxLossPerPosition largest worst-case loss of one new position
 * @param maxLossPerUnderlying largest combined worst-case loss in one underlying
 * @param maxLossPerSector largest combined worst-case loss in one sector
 * @param maxLossPerCorrelationGroup largest combined worst-case loss in one group of correlated underlyings
 * @param maxAbsNetDelta largest absolute portfolio delta, in shares of exposure (beta-weighting is the caller's)
 * @param maxAbsNetVega largest absolute portfolio vega, in dollars per volatility point
 * @param maxDrawdown drawdown from peak equity at which new risk stops
 * @param maxDailyLoss loss today at which new risk stops
 * @param minCashReserve cash that must stay unused
 * @param maxStressLoss largest portfolio loss allowed in the worst stress scenario
 * @param maxOpenPositions most positions open at once
 * @param maxStateAge oldest risk state that may be used for a decision
 * @param recoverySizeFraction share of normal size allowed while recovering from a halt
 */
public record RiskPolicy(
        String version,
        BigDecimal maxLossPerPosition,
        BigDecimal maxLossPerUnderlying,
        BigDecimal maxLossPerSector,
        BigDecimal maxLossPerCorrelationGroup,
        BigDecimal maxAbsNetDelta,
        BigDecimal maxAbsNetVega,
        BigDecimal maxDrawdown,
        BigDecimal maxDailyLoss,
        BigDecimal minCashReserve,
        BigDecimal maxStressLoss,
        int maxOpenPositions,
        Duration maxStateAge,
        BigDecimal recoverySizeFraction) {

    public static final String DEFAULT_VERSION = "risk-2026.12.0";

    public RiskPolicy {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(maxStateAge, "maxStateAge");
        for (BigDecimal f : new BigDecimal[] {maxLossPerPosition, maxLossPerUnderlying, maxLossPerSector,
                maxLossPerCorrelationGroup, maxDrawdown, maxDailyLoss, minCashReserve, maxStressLoss,
                recoverySizeFraction}) {
            Objects.requireNonNull(f, "limit");
            if (f.signum() < 0 || f.compareTo(BigDecimal.ONE) > 0) {
                throw new IllegalArgumentException("Fractional limits must be between 0 and 1");
            }
        }
        Objects.requireNonNull(maxAbsNetDelta, "maxAbsNetDelta");
        Objects.requireNonNull(maxAbsNetVega, "maxAbsNetVega");
        if (maxOpenPositions < 0) {
            throw new IllegalArgumentException("maxOpenPositions cannot be negative");
        }
    }

    /** Conservative defaults for a small paper account. */
    public static RiskPolicy defaults() {
        return new RiskPolicy(DEFAULT_VERSION,
                new BigDecimal("0.02"), new BigDecimal("0.05"), new BigDecimal("0.15"), new BigDecimal("0.10"),
                new BigDecimal("500"), new BigDecimal("1000"),
                new BigDecimal("0.15"), new BigDecimal("0.03"), new BigDecimal("0.20"), new BigDecimal("0.10"),
                10, Duration.ofMinutes(5), new BigDecimal("0.50"));
    }
}
