package com.aioptionstrading.risk;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * Checks the portfolio as it stands, between trades, against the same limits the guardian applies
 * before each trade. Markets move after a trade is approved, so a portfolio that was inside every
 * limit can drift out of them. The monitor only reports; acting on a breach is up to the caller.
 *
 * <p>Hard breaches (unknown or stale state, drawdown, daily loss, borrowing that was not turned on,
 * or a thin maintenance cushion) mean new risk must stop. Soft ones name the exposure to reduce.
 */
public final class PortfolioRiskMonitor {

    private final RiskPolicy policy;
    private final FinancingPolicy financing;

    public PortfolioRiskMonitor(RiskPolicy policy, FinancingPolicy financing) {
        this.policy = Objects.requireNonNull(policy, "policy");
        this.financing = Objects.requireNonNull(financing, "financing");
    }

    public RiskAssessment assess(RiskState state, MarginUsage margin, Instant now) {
        String version = policy.version() + "+" + financing.version();
        List<RiskBreach> out = new ArrayList<>();
        if (state == null) {
            out.add(new RiskBreach(RiskBreach.Kind.STATE_UNKNOWN, RiskBreach.Severity.HARD, "portfolio", null, null,
                    "Risk state is unknown"));
            return new RiskAssessment(now, version, out);
        }
        if (!state.reconciled()) {
            out.add(new RiskBreach(RiskBreach.Kind.STATE_UNKNOWN, RiskBreach.Severity.HARD, "portfolio", null, null,
                    "The platform and the broker disagree about the account"));
        }
        Duration age = Duration.between(state.asOf(), now);
        if (age.isNegative()) {
            out.add(new RiskBreach(RiskBreach.Kind.STATE_STALE, RiskBreach.Severity.HARD, "portfolio",
                    BigDecimal.ZERO, BigDecimal.valueOf(age.toSeconds()),
                    "Risk state is dated " + age.negated().toSeconds() + "s in the future"));
        } else if (age.compareTo(policy.maxStateAge()) > 0) {
            out.add(new RiskBreach(RiskBreach.Kind.STATE_STALE, RiskBreach.Severity.HARD, "portfolio",
                    BigDecimal.valueOf(policy.maxStateAge().toSeconds()), BigDecimal.valueOf(age.toSeconds()),
                    "Risk state is " + age.toSeconds() + "s old"));
        }
        BigDecimal equity = state.equity();
        if (equity.signum() <= 0) {
            out.add(new RiskBreach(RiskBreach.Kind.DRAWDOWN, RiskBreach.Severity.HARD, "portfolio", null, equity,
                    "Equity is zero or negative"));
            return new RiskAssessment(now, version, out);
        }
        portfolioLimits(state, equity, out);
        concentration(state, equity, Exposure::positionId, RiskBreach.Kind.POSITION_LOSS,
                policy.maxLossPerPosition(), out);
        concentration(state, equity, Exposure::underlying, RiskBreach.Kind.UNDERLYING_CONCENTRATION,
                policy.maxLossPerUnderlying(), out);
        concentration(state, equity, Exposure::sector, RiskBreach.Kind.SECTOR_CONCENTRATION,
                policy.maxLossPerSector(), out);
        concentration(state, equity, Exposure::correlationGroup, RiskBreach.Kind.CORRELATED_CONCENTRATION,
                policy.maxLossPerCorrelationGroup(), out);
        financing(margin == null ? MarginUsage.none() : margin, equity, out);
        return new RiskAssessment(now, version, out);
    }

    private void portfolioLimits(RiskState s, BigDecimal equity, List<RiskBreach> out) {
        if (s.peakEquity().signum() > 0) {
            BigDecimal drawdown = s.peakEquity().subtract(equity).divide(s.peakEquity(), 6, RoundingMode.HALF_UP);
            if (drawdown.compareTo(policy.maxDrawdown()) >= 0) {
                out.add(new RiskBreach(RiskBreach.Kind.DRAWDOWN, RiskBreach.Severity.HARD, "portfolio",
                        policy.maxDrawdown(), drawdown, "Drawdown from peak is " + pct(drawdown)));
            }
        }
        // Same measure as CapitalGuardian: today's loss as a share of current equity.
        if (s.pnlToday().signum() < 0) {
            BigDecimal loss = s.pnlToday().negate().divide(equity, 6, RoundingMode.HALF_EVEN);
            if (loss.compareTo(policy.maxDailyLoss()) >= 0) {
                out.add(new RiskBreach(RiskBreach.Kind.DAILY_LOSS, RiskBreach.Severity.HARD, "portfolio",
                        policy.maxDailyLoss(), loss, "Loss today is " + pct(loss)));
            }
        }
        if (s.netDelta().abs().compareTo(policy.maxAbsNetDelta()) > 0) {
            out.add(new RiskBreach(RiskBreach.Kind.NET_DELTA, RiskBreach.Severity.SOFT, "portfolio",
                    policy.maxAbsNetDelta(), s.netDelta(), "Net delta is " + s.netDelta().toPlainString()));
        }
        if (s.netVega().abs().compareTo(policy.maxAbsNetVega()) > 0) {
            out.add(new RiskBreach(RiskBreach.Kind.NET_VEGA, RiskBreach.Severity.SOFT, "portfolio",
                    policy.maxAbsNetVega(), s.netVega(), "Net vega is " + s.netVega().toPlainString()));
        }
        BigDecimal stress = s.stressLoss().divide(equity, 6, RoundingMode.HALF_UP);
        if (stress.compareTo(policy.maxStressLoss()) > 0) {
            out.add(new RiskBreach(RiskBreach.Kind.STRESS_LOSS, RiskBreach.Severity.SOFT, "portfolio",
                    policy.maxStressLoss(), stress, "Worst-scenario loss is " + pct(stress) + " of equity"));
        }
        BigDecimal reserve = equity.multiply(policy.minCashReserve());
        if (s.freeCash().compareTo(reserve) < 0) {
            out.add(new RiskBreach(RiskBreach.Kind.CASH_RESERVE, RiskBreach.Severity.SOFT, "portfolio", reserve,
                    s.freeCash(), "Free cash is below the reserve"));
        }
        if (s.openPositions() > policy.maxOpenPositions()) {
            out.add(new RiskBreach(RiskBreach.Kind.OPEN_POSITIONS, RiskBreach.Severity.SOFT, "portfolio",
                    BigDecimal.valueOf(policy.maxOpenPositions()), BigDecimal.valueOf(s.openPositions()),
                    s.openPositions() + " positions are open"));
        }
    }

    private void concentration(RiskState s, BigDecimal equity, Function<Exposure, String> key, RiskBreach.Kind kind,
            BigDecimal limit, List<RiskBreach> out) {
        Map<String, BigDecimal> byKey = new TreeMap<>();
        for (Exposure e : s.exposures()) {
            String k = key.apply(e);
            if (k != null) {
                byKey.merge(k, e.maxLoss(), BigDecimal::add);
            }
        }
        byKey.forEach((k, loss) -> {
            BigDecimal share = loss.divide(equity, 6, RoundingMode.HALF_UP);
            if (share.compareTo(limit) > 0) {
                out.add(new RiskBreach(kind, RiskBreach.Severity.SOFT, k, limit, share,
                        "Worst-case loss in " + (kind == RiskBreach.Kind.POSITION_LOSS ? "position " : "") + k
                                + " is " + pct(share) + " of equity"));
            }
        });
    }

    private void financing(MarginUsage m, BigDecimal equity, List<RiskBreach> out) {
        if (m.borrowed().signum() > 0) {
            if (!m.enabled()) {
                out.add(new RiskBreach(RiskBreach.Kind.UNAUTHORIZED_BORROWING, RiskBreach.Severity.HARD, "account",
                        BigDecimal.ZERO, m.borrowed(), "The account is borrowing although margin is not turned on"));
                return;
            }
            BigDecimal share = m.borrowed().divide(equity, 6, RoundingMode.HALF_UP);
            if (share.compareTo(financing.maxBorrowedFraction()) > 0) {
                out.add(new RiskBreach(RiskBreach.Kind.BORROWING, RiskBreach.Severity.SOFT, "account",
                        financing.maxBorrowedFraction(), share, "Borrowing is " + pct(share) + " of equity"));
            }
            if (m.annualRate().compareTo(financing.maxAnnualRate()) > 0) {
                out.add(new RiskBreach(RiskBreach.Kind.FINANCING_RATE, RiskBreach.Severity.SOFT, "account",
                        financing.maxAnnualRate(), m.annualRate(), "Loan rate is " + pct(m.annualRate())
                                + ", costing " + m.dailyInterest().toPlainString() + " a day"));
            }
        }
        // Short options carry a maintenance requirement even without a cash loan.
        BigDecimal cushion = m.maintenanceCushion();
        if (cushion != null && cushion.compareTo(financing.minMaintenanceCushion()) < 0) {
            out.add(new RiskBreach(RiskBreach.Kind.MAINTENANCE_CUSHION, RiskBreach.Severity.HARD, "account",
                    financing.minMaintenanceCushion(), cushion,
                    "Equity is only " + pct(cushion) + " over the maintenance requirement"));
        }
    }

    private static String pct(BigDecimal fraction) {
        return fraction.movePointRight(2).setScale(1, RoundingMode.HALF_UP).toPlainString() + "%";
    }
}
