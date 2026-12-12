package com.aioptionstrading.exit;

import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.strategy.evaluation.Holding;
import com.aioptionstrading.strategy.evaluation.PositionGreeks;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * An open position as the exit engine sees it. Money is in dollars per strategy unit with the
 * contract multiplier applied.
 *
 * @param positionId stable id of the position, used to coordinate its exits
 * @param units whole strategy units held
 * @param entryValue net paid to open one unit: positive for a debit, negative for a credit
 * @param closeValue net received to close one unit now at executable prices (bids for long legs,
 *     asks for short legs) after closing costs: negative when closing costs money
 * @param maxProfitPerUnit most one unit can make, or {@code null} when unbounded
 * @param maxLossPerUnit worst-case loss of one unit, or {@code null} when unbounded
 * @param expiration nearest expiration among the legs
 * @param shortLegs short option legs, for assignment risk
 * @param holdings what is held, for checking rolls and transformations
 * @param quotedAt time of the quotes behind {@code closeValue}
 */
public record ManagedPosition(
        String positionId,
        String underlying,
        String sector,
        String correlationGroup,
        int units,
        BigDecimal entryValue,
        BigDecimal closeValue,
        BigDecimal maxProfitPerUnit,
        BigDecimal maxLossPerUnit,
        LocalDate expiration,
        PositionGreeks greeks,
        List<ShortLeg> shortLegs,
        List<Holding> holdings,
        Instant quotedAt) {

    /**
     * A short option leg. {@code intrinsic} and {@code extrinsic} are per share of the deliverable;
     * {@code dividendBeforeExpiry} is the dividend per share of an ex-date before expiration, or zero.
     */
    public record ShortLeg(OccSymbol contract, BigDecimal intrinsic, BigDecimal extrinsic,
            BigDecimal dividendBeforeExpiry) {
        public ShortLeg {
            Objects.requireNonNull(contract, "contract");
            Objects.requireNonNull(intrinsic, "intrinsic");
            Objects.requireNonNull(extrinsic, "extrinsic");
            dividendBeforeExpiry = dividendBeforeExpiry == null ? BigDecimal.ZERO : dividendBeforeExpiry;
        }
    }

    public ManagedPosition {
        Objects.requireNonNull(positionId, "positionId");
        Objects.requireNonNull(underlying, "underlying");
        Objects.requireNonNull(entryValue, "entryValue");
        Objects.requireNonNull(closeValue, "closeValue");
        Objects.requireNonNull(expiration, "expiration");
        Objects.requireNonNull(quotedAt, "quotedAt");
        if (units <= 0) {
            throw new IllegalArgumentException("Units must be positive");
        }
        if (maxLossPerUnit == null && entryValue.signum() <= 0) {
            throw new IllegalArgumentException("A position opened for a credit needs a bounded worst-case loss");
        }
        shortLegs = shortLegs == null ? List.of() : List.copyOf(shortLegs);
        holdings = holdings == null ? List.of() : List.copyOf(holdings);
    }

    /** Gain of one unit if closed now. */
    public BigDecimal gainPerUnit() {
        return closeValue.subtract(entryValue);
    }

    /** What gains and losses are measured against: the worst-case loss, or the debit paid. */
    public BigDecimal riskBase() {
        BigDecimal base = maxLossPerUnit != null ? maxLossPerUnit : entryValue;
        return base.signum() > 0 ? base : BigDecimal.ONE;
    }

    /** Gain as a fraction of the risk base. */
    public BigDecimal returnOnRisk(BigDecimal gain) {
        return gain.divide(riskBase(), 6, RoundingMode.HALF_EVEN);
    }

    /** Share of the most this unit can make that is already made, or {@code null} when unbounded. */
    public BigDecimal profitCapture() {
        if (maxProfitPerUnit == null || maxProfitPerUnit.signum() <= 0) {
            return null;
        }
        return gainPerUnit().divide(maxProfitPerUnit, 6, RoundingMode.HALF_EVEN);
    }
}
