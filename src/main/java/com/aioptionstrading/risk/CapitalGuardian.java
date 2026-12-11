package com.aioptionstrading.risk;

import com.aioptionstrading.decision.DecisionType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The deterministic pre-trade risk check. The same proposal, state, kill switch and time always
 * give the same verdict. It never raises a limit: the approved quantity is the smallest that every
 * check allows.
 *
 * <p>Order of checks: unknown, unreconciled or stale state rejects everything, because nothing
 * can be judged safely. Then exits and reductions are approved, even while halted or with no
 * equity left, because they only take risk off. Everything else needs positive equity and must
 * pass the kill switch, registry eligibility, bounded loss, liquidity, drawdown, daily loss and
 * position count, and is then sized to fit per-position, underlying, sector, correlation-group,
 * cash reserve, Greek and stress limits. An {@code ADD} must name the position it adds to, and
 * the per-position limit counts that position's existing risk. Recovery after a halt then cuts
 * the size those limits allow.
 */
public final class CapitalGuardian {

    private final RiskPolicy policy;

    public CapitalGuardian(RiskPolicy policy) {
        this.policy = Objects.requireNonNull(policy, "policy");
    }

    public RiskPolicy policy() {
        return policy;
    }

    public RiskVerdict check(TradeProposal p, RiskState state, KillSwitchState killSwitch, Instant now) {
        List<String> reasons = new ArrayList<>();
        if (state == null) {
            return reject(p, killSwitch, now, List.of("Risk state is unknown"));
        }
        if (!state.reconciled()) {
            reasons.add("Risk state is not reconciled with the broker");
        }
        Duration age = Duration.between(state.asOf(), now);
        if (age.isNegative() || age.compareTo(policy.maxStateAge()) > 0) {
            reasons.add("Risk state from " + state.asOf() + " is older than " + policy.maxStateAge());
        }
        if (!reasons.isEmpty()) {
            return reject(p, killSwitch, now, reasons);
        }
        if (p.reducesRisk()) {
            return new RiskVerdict(RiskVerdict.Status.APPROVED, p.quantity(), p.quantity(),
                    List.of("Takes risk off"), policy.version(), killSwitch, now);
        }
        if (state.equity().signum() <= 0) {
            return reject(p, killSwitch, now, List.of("Equity is not positive"));
        }

        BigDecimal equity = state.equity();
        if (killSwitch == KillSwitchState.HALTED) {
            reasons.add("Trading is halted: only exits and reductions are allowed");
        }
        if (!p.executionEligible()) {
            reasons.add("Strategy is not eligible for execution");
        }
        if (p.maxLossPerUnit() == null) {
            reasons.add("Loss is unbounded");
        }
        if (!p.liquidityAcceptable()) {
            reasons.add("Fails liquidity checks");
        }
        BigDecimal drawdown = state.peakEquity().signum() > 0
                ? state.peakEquity().subtract(equity).divide(state.peakEquity(), 6, RoundingMode.HALF_EVEN)
                : BigDecimal.ZERO;
        if (drawdown.compareTo(policy.maxDrawdown()) >= 0) {
            reasons.add("Drawdown " + pct(drawdown) + " has reached the " + pct(policy.maxDrawdown()) + " limit");
        }
        BigDecimal dailyLoss = state.pnlToday().negate().divide(equity, 6, RoundingMode.HALF_EVEN);
        if (dailyLoss.compareTo(policy.maxDailyLoss()) >= 0) {
            reasons.add("Today's loss " + pct(dailyLoss) + " has reached the " + pct(policy.maxDailyLoss()) + " limit");
        }
        if (p.action() == DecisionType.ENTER && state.openPositions() >= policy.maxOpenPositions()) {
            reasons.add("Already at " + policy.maxOpenPositions() + " open positions");
        }
        if (p.action() == DecisionType.ADD && p.positionId() == null) {
            reasons.add("An addition must name the position it adds to");
        }
        if (!reasons.isEmpty()) {
            return reject(p, killSwitch, now, reasons);
        }

        long cap = p.quantity();
        List<String> limits = new ArrayList<>();
        BigDecimal unitLoss = p.maxLossPerUnit();
        BigDecimal positionRisk = p.action() == DecisionType.ADD
                ? state.maxLossWhere(e -> p.positionId().equals(e.positionId()))
                : BigDecimal.ZERO;
        cap = limit(cap, budget(policy.maxLossPerPosition(), equity, positionRisk), unitLoss,
                "worst-case loss per position", limits);
        cap = limit(cap, budget(policy.maxLossPerUnderlying(), equity,
                state.maxLossWhere(e -> e.underlying().equals(p.underlying()))), unitLoss,
                "worst-case loss in " + p.underlying(), limits);
        if (p.sector() != null) {
            cap = limit(cap, budget(policy.maxLossPerSector(), equity,
                    state.maxLossWhere(e -> p.sector().equals(e.sector()))), unitLoss,
                    "worst-case loss in sector " + p.sector(), limits);
        }
        if (p.correlationGroup() != null) {
            cap = limit(cap, budget(policy.maxLossPerCorrelationGroup(), equity,
                    state.maxLossWhere(e -> p.correlationGroup().equals(e.correlationGroup()))), unitLoss,
                    "worst-case loss in correlated group " + p.correlationGroup(), limits);
        }
        BigDecimal reserve = policy.minCashReserve().multiply(equity);
        cap = limit(cap, state.freeCash().subtract(reserve), p.cashPerUnit(), "cash after the "
                + pct(policy.minCashReserve()) + " reserve, collateral and working orders", limits);
        cap = limit(cap, budget(policy.maxStressLoss(), equity, state.stressLoss()), p.stressLossPerUnit(),
                "loss in the worst stress scenario", limits);
        cap = greekLimit(cap, state.netDelta(), p.deltaPerUnit(), policy.maxAbsNetDelta(), "net delta", limits);
        cap = greekLimit(cap, state.netVega(), p.vegaPerUnit(), policy.maxAbsNetVega(), "net vega", limits);
        if (killSwitch == KillSwitchState.RECOVERY) {
            long recoveryCap = BigDecimal.valueOf(cap).multiply(policy.recoverySizeFraction())
                    .setScale(0, RoundingMode.FLOOR).longValue();
            if (recoveryCap < cap) {
                cap = recoveryCap;
                limits.add("recovery after a halt allows " + pct(policy.recoverySizeFraction()) + " of normal size");
            }
        }

        int approved = (int) Math.max(0, Math.min(cap, p.quantity()));
        if (approved == 0) {
            return reject(p, killSwitch, now, limits.stream().map(l -> "No room within " + l).toList());
        }
        if (approved < p.quantity()) {
            return new RiskVerdict(RiskVerdict.Status.RESIZED, p.quantity(), approved,
                    limits.stream().map(l -> "Reduced to fit " + l).toList(), policy.version(), killSwitch, now);
        }
        return new RiskVerdict(RiskVerdict.Status.APPROVED, p.quantity(), approved, List.of("Within all limits"),
                policy.version(), killSwitch, now);
    }

    private static BigDecimal budget(BigDecimal fraction, BigDecimal equity, BigDecimal used) {
        return fraction.multiply(equity).subtract(used);
    }

    /** Caps quantity so that quantity * perUnit stays within room; records the limit when it binds. */
    private static long limit(long cap, BigDecimal room, BigDecimal perUnit, String name, List<String> limits) {
        if (perUnit == null || perUnit.signum() <= 0) {
            return cap;
        }
        long allowed = room.signum() <= 0 ? 0
                : room.divide(perUnit, 0, RoundingMode.FLOOR).min(BigDecimal.valueOf(Integer.MAX_VALUE)).longValue();
        if (allowed < cap) {
            limits.add(name);
            return allowed;
        }
        return cap;
    }

    /**
     * Caps quantity so |current + q * perUnit| stays within max. A trade that moves toward zero may
     * continue until it reaches the limit on the other side.
     */
    private static long greekLimit(long cap, BigDecimal current, BigDecimal perUnit, BigDecimal max, String name,
            List<String> limits) {
        if (perUnit.signum() == 0) {
            return cap;
        }
        BigDecimal room = perUnit.signum() > 0 ? max.subtract(current) : max.add(current);
        long allowed;
        if (room.signum() < 0) {
            allowed = 0;
        } else {
            allowed = room.divide(perUnit.abs(), 0, RoundingMode.FLOOR)
                    .min(BigDecimal.valueOf(Integer.MAX_VALUE)).longValue();
        }
        if (allowed < cap) {
            limits.add(name + " limit of " + max.toPlainString());
            return allowed;
        }
        return cap;
    }

    private RiskVerdict reject(TradeProposal p, KillSwitchState killSwitch, Instant now, List<String> reasons) {
        return new RiskVerdict(RiskVerdict.Status.REJECTED, p.quantity(), 0, reasons, policy.version(), killSwitch,
                now);
    }

    private static String pct(BigDecimal fraction) {
        return fraction.multiply(BigDecimal.valueOf(100)).setScale(1, RoundingMode.HALF_EVEN).stripTrailingZeros()
                .toPlainString() + "%";
    }
}
