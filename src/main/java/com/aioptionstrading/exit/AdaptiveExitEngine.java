package com.aioptionstrading.exit;

import com.aioptionstrading.exit.ExitContext.Thesis;
import com.aioptionstrading.exit.ExitContext.Trend;
import com.aioptionstrading.common.MarketTime;
import com.aioptionstrading.risk.CapitalGuardian;
import com.aioptionstrading.risk.RiskVerdict;
import com.aioptionstrading.strategy.evaluation.TransformationValidator;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Decides, for one open position, whether to hold, protect, sell part, close, roll or transform it.
 * The same position, context and state always give the same decision.
 *
 * <p>Order of rules:
 * <ol>
 *   <li>An exit already proposed or working, or quotes older than the policy allows, give
 *       {@link ExitAction#DEFER}: nothing is decided twice and nothing is decided on stale prices.
 *   <li>An invalidated thesis closes the position.
 *   <li>A loss beyond the stop closes it; the stop is tighter while the thesis is weakened.
 *   <li>Within the days-to-expiry floor, or with a short leg at risk of early assignment, the
 *       position is rolled when a checked roll is offered and approved, and closed otherwise.
 *   <li>Once the best gain passes the trailing activation, giving back more than the allowed share
 *       of it closes the position. The allowance tightens when the trend or thesis turn.
 *   <li>A position with bounded profit closes at the profit target, unless a trailing stop is
 *       already active, the thesis is valid, the trend is with it, there is no adverse news, the
 *       evidence is fresh, it is not near expiry and recorded evidence (when given) favours holding:
 *       then it runs under trailing protection until the full-capture level.
 *   <li>On fresh evidence, a multi-unit position sells part once at the partial level.
 *   <li>On fresh evidence, a transformation offered while the trend or thesis no longer fully
 *       support the trade is taken when it is for this underlying and the same number of units, the
 *       steps are safe and the Capital Guardian approves the new position.
 *   <li>Otherwise it holds.
 * </ol>
 *
 * <p>Thesis, trend and news evidence older than the policy allows is treated as unknown, so only
 * the mechanical rules (loss, expiry, assignment, trailing, profit target) can act: no partial sale
 * and no transformation. The best gain is only ever taken from a fresh quote.
 */
public final class AdaptiveExitEngine {

    private final ExitPolicy policy;
    private final CapitalGuardian guardian;
    private final TransformationValidator validator = new TransformationValidator();

    public AdaptiveExitEngine(ExitPolicy policy, CapitalGuardian guardian) {
        this.policy = Objects.requireNonNull(policy, "policy");
        this.guardian = Objects.requireNonNull(guardian, "guardian");
    }

    public ExitPolicy policy() {
        return policy;
    }

    public ExitDecision evaluate(ManagedPosition p, ExitContext c, ExitState state) {
        ExitState known = state != null ? state : ExitState.start(p);
        BigDecimal gain = p.gainPerUnit();
        if (c.workingExitOrder()) {
            return decide(p, c, ExitAction.DEFER, 0, null, known,
                    List.of("An exit for this position is already proposed or working"), null, null);
        }
        Duration quoteAge = Duration.between(p.quotedAt(), c.now());
        if (quoteAge.isNegative() || quoteAge.compareTo(policy.maxQuoteAge()) > 0) {
            return decide(p, c, ExitAction.DEFER, 0, null, known,
                    List.of("Quotes from " + p.quotedAt() + " are older than " + policy.maxQuoteAge()), null, null);
        }
        ExitState next = known.observe(gain);
        boolean evidenceFresh = c.evidenceAsOf() != null
                && !Duration.between(c.evidenceAsOf(), c.now()).isNegative()
                && Duration.between(c.evidenceAsOf(), c.now()).compareTo(policy.maxEvidenceAge()) <= 0;
        Thesis thesis = evidenceFresh ? c.thesis() : Thesis.UNKNOWN;
        Trend trend = evidenceFresh ? c.trend() : Trend.NEUTRAL;
        List<String> notes = new ArrayList<>();
        if (!evidenceFresh) {
            notes.add("Thesis, trend and news evidence is missing or stale; only mechanical exits apply");
        }
        BigDecimal ror = p.returnOnRisk(gain);
        BigDecimal trailingStop = trailingStop(p, next, thesis, trend, c.adverseNews() && evidenceFresh);

        if (thesis == Thesis.INVALIDATED) {
            return exit(p, c, ExitAction.THESIS_EXIT, trailingStop, next, notes, "The thesis is invalidated");
        }
        BigDecimal stop = thesis == Thesis.WEAKENED ? policy.weakenedStopLoss() : policy.stopLoss();
        if (ror.compareTo(stop.negate()) <= 0) {
            return exit(p, c, ExitAction.LOSS_EXIT, trailingStop, next, notes, "Loss of " + pct(ror.negate())
                    + " of risk reached the " + pct(stop) + " stop" + (thesis == Thesis.WEAKENED
                            ? " for a weakened thesis" : ""));
        }

        long daysLeft = ChronoUnit.DAYS.between(LocalDate.ofInstant(c.now(), MarketTime.ZONE), p.expiration());
        String assignment = assignmentRisk(p, daysLeft);
        if (daysLeft <= policy.minDaysToExpiry() || assignment != null) {
            String why = assignment != null ? assignment
                    : daysLeft + " days to expiration is within the " + policy.minDaysToExpiry() + "-day floor";
            ExitDecision roll = replacement(p, c, RollCandidate.Kind.ROLL, trailingStop, next, notes, why);
            if (roll != null) {
                return roll;
            }
            return exit(p, c, assignment != null ? ExitAction.ASSIGNMENT_EXIT : ExitAction.EXPIRY_EXIT, trailingStop,
                    next, notes, why);
        }

        if (trailingStop != null && gain.compareTo(trailingStop) <= 0) {
            return exit(p, c, ExitAction.TRAILING_EXIT, trailingStop, next, notes, "Gain fell to " + money(gain)
                    + " per unit, at or below the trailing stop of " + money(trailingStop) + " from a best of "
                    + money(next.highWaterGain()));
        }

        BigDecimal capture = p.profitCapture();
        if (capture != null && capture.compareTo(policy.profitTarget()) >= 0) {
            if (capture.compareTo(policy.fullCapture()) >= 0) {
                return exit(p, c, ExitAction.PROFIT_EXIT, trailingStop, next, notes, pct(capture)
                        + " of the maximum profit is taken, at or above " + pct(policy.fullCapture()));
            }
            List<String> blockers = runBlockers(c, thesis, trend, evidenceFresh, trailingStop);
            if (!blockers.isEmpty()) {
                List<String> why = new ArrayList<>(notes);
                why.add(pct(capture) + " of the maximum profit reached the " + pct(policy.profitTarget()) + " target");
                why.addAll(blockers);
                return decide(p, c, ExitAction.PROFIT_EXIT, p.units(), trailingStop, next, why, null, null);
            }
            notes.add(pct(capture) + " of the maximum profit is past the target; letting it run to "
                    + pct(policy.fullCapture()) + " under trailing protection");
        }

        if (evidenceFresh && p.units() >= 2 && p.units() == next.unitsAtStart()
                && ror.compareTo(policy.partialAt()) >= 0) {
            int sell = BigDecimal.valueOf(p.units()).multiply(policy.partialFraction())
                    .setScale(0, RoundingMode.FLOOR).intValue();
            sell = Math.min(Math.max(sell, 1), p.units() - 1);
            List<String> why = new ArrayList<>(notes);
            why.add("Gain of " + pct(ror) + " of risk reached the " + pct(policy.partialAt()) + " partial level; selling "
                    + sell + " of " + p.units() + " units and keeping " + (p.units() - sell));
            return decide(p, c, ExitAction.PARTIAL_SALE, sell, trailingStop, next, why, null, null);
        }

        if (evidenceFresh && c.candidate() != null && c.candidate().kind() == RollCandidate.Kind.TRANSFORM
                && (thesis != Thesis.VALID || trend != Trend.WITH)) {
            ExitDecision transform = replacement(p, c, RollCandidate.Kind.TRANSFORM, trailingStop, next, notes,
                    "The trend or thesis no longer fully supports the trade");
            if (transform != null) {
                return transform;
            }
        }

        List<String> why = new ArrayList<>(notes);
        why.add(trailingStop == null ? "No exit rule applies"
                : "Holding with a trailing stop at " + money(trailingStop) + " per unit");
        return decide(p, c, ExitAction.HOLD, 0, trailingStop, next, why, null, null);
    }

    /** Reasons the position may not run past its profit target, or none when it may. */
    private List<String> runBlockers(ExitContext c, Thesis thesis, Trend trend, boolean evidenceFresh,
            BigDecimal trailingStop) {
        List<String> blockers = new ArrayList<>();
        if (trailingStop == null) {
            // Running past the target is only safe while a trailing stop protects the gain.
            blockers.add("No trailing stop is active yet to protect the gain");
        }
        if (!evidenceFresh) {
            blockers.add("Without fresh evidence the target is taken");
        } else {
            if (thesis != Thesis.VALID) {
                blockers.add("The thesis is " + thesis.name().toLowerCase());
            }
            if (trend != Trend.WITH) {
                blockers.add("The trend is " + (trend == Trend.AGAINST ? "against the position" : "neutral"));
            }
            if (c.adverseNews()) {
                blockers.add("There is adverse news");
            }
        }
        HistoricalEdge edge = c.edge();
        if (edge != null && edge.sampleSize() >= policy.minEdgeSample() && edge.holdReturn().signum() <= 0) {
            blockers.add(edge.source() + " evidence from " + edge.sampleSize() + " trades shows no edge in holding on");
        }
        return blockers;
    }

    private BigDecimal trailingStop(ManagedPosition p, ExitState state, Thesis thesis, Trend trend, boolean news) {
        BigDecimal activation = policy.trailingActivation().multiply(p.riskBase());
        if (state.highWaterGain().compareTo(activation) < 0) {
            return null;
        }
        boolean supportive = thesis == Thesis.VALID && trend == Trend.WITH && !news;
        BigDecimal giveback = supportive ? policy.trailingGiveback() : policy.tightGiveback();
        return state.highWaterGain().multiply(BigDecimal.ONE.subtract(giveback)).setScale(2, RoundingMode.HALF_EVEN);
    }

    private String assignmentRisk(ManagedPosition p, long daysLeft) {
        for (ManagedPosition.ShortLeg leg : p.shortLegs()) {
            if (leg.intrinsic().signum() <= 0) {
                continue;
            }
            if (leg.extrinsic().compareTo(policy.assignmentExtrinsic()) < 0) {
                return "Short " + leg.contract().compact() + " is in the money with " + money(leg.extrinsic())
                        + " of time value per share, so early assignment is likely";
            }
            if (leg.dividendBeforeExpiry().compareTo(leg.extrinsic()) > 0) {
                return "Short " + leg.contract().compact() + " is in the money and its " + money(leg.extrinsic())
                        + " of time value is below the " + money(leg.dividendBeforeExpiry())
                        + " dividend before expiration";
            }
        }
        return null;
    }

    /**
     * A roll or transformation when one of the asked kind is offered, its steps leave nothing
     * uncovered and the Capital Guardian approves the whole new position; otherwise {@code null},
     * with the reasons added to {@code notes}.
     */
    private ExitDecision replacement(ManagedPosition p, ExitContext c, RollCandidate.Kind kind,
            BigDecimal trailingStop, ExitState next, List<String> notes, String why) {
        RollCandidate candidate = c.candidate();
        if (candidate == null || candidate.kind() != kind) {
            return null;
        }
        String label = kind == RollCandidate.Kind.ROLL ? "Roll" : "Transformation";
        String mismatch = mismatch(p, candidate);
        if (mismatch != null) {
            notes.add(label + " to " + candidate.description() + " is not safe: " + mismatch);
            return null;
        }
        TransformationValidator.Plan plan = validator.plan(p.holdings(), candidate.target(), candidate.cash(),
                candidate.buyPriceLimits());
        if (!plan.safe()) {
            notes.add(label + " to " + candidate.description() + " is not safe: " + String.join("; ", plan.problems()));
            return null;
        }
        RiskVerdict verdict = guardian.check(candidate.proposal(), c.riskState(), c.killSwitch(), c.now());
        if (verdict.status() != RiskVerdict.Status.APPROVED) {
            notes.add(label + " to " + candidate.description() + " was not approved in full: "
                    + String.join("; ", verdict.reasons()));
            return null;
        }
        List<String> reasons = new ArrayList<>(notes);
        reasons.add(why);
        reasons.add(label + " to " + candidate.description() + " passed the coverage check and the Capital Guardian");
        ExitAction action = kind == RollCandidate.Kind.ROLL ? ExitAction.ROLL : ExitAction.TRANSFORM;
        return decide(p, c, action, p.units(), trailingStop, next, reasons, plan, verdict, candidate);
    }

    /**
     * Why the candidate's holdings or Guardian proposal do not describe the same position, or
     * {@code null}. The Guardian judges the proposal, so it has to be for the underlying and the
     * number of strategy units the target holds: the largest whole number dividing every option
     * leg's quantity.
     */
    private static String mismatch(ManagedPosition p, RollCandidate candidate) {
        if (!p.underlying().equals(candidate.proposal().underlying())) {
            return "the risk proposal is for " + candidate.proposal().underlying() + ", not " + p.underlying();
        }
        long units = 0;
        for (var h : concat(p.holdings(), candidate.target())) {
            if (h.option() != null && !h.option().root().equals(p.underlying())) {
                return "holding " + h.option().compact() + " is not in " + p.underlying();
            }
        }
        for (var h : candidate.target()) {
            if (h.option() != null && h.quantity() != 0) {
                units = java.math.BigInteger.valueOf(units).gcd(java.math.BigInteger.valueOf(Math.abs(h.quantity())))
                        .longValue();
            }
        }
        if (units != 0 && candidate.proposal().quantity() != units) {
            return "the risk proposal is for " + candidate.proposal().quantity() + " units but the new position holds "
                    + units;
        }
        return null;
    }

    private static <T> List<T> concat(List<T> a, List<T> b) {
        List<T> all = new ArrayList<>(a);
        all.addAll(b);
        return all;
    }

    private ExitDecision exit(ManagedPosition p, ExitContext c, ExitAction action, BigDecimal trailingStop,
            ExitState next, List<String> notes, String why) {
        List<String> reasons = new ArrayList<>(notes);
        reasons.add(why);
        return decide(p, c, action, p.units(), trailingStop, next, reasons, null, null);
    }

    private ExitDecision decide(ManagedPosition p, ExitContext c, ExitAction action, int units,
            BigDecimal trailingStop, ExitState next, List<String> reasons, TransformationValidator.Plan plan,
            RiskVerdict verdict) {
        return decide(p, c, action, units, trailingStop, next, reasons, plan, verdict, null);
    }

    private ExitDecision decide(ManagedPosition p, ExitContext c, ExitAction action, int units,
            BigDecimal trailingStop, ExitState next, List<String> reasons, TransformationValidator.Plan plan,
            RiskVerdict verdict, RollCandidate replacement) {
        return new ExitDecision(p.positionId(), action, units, p.gainPerUnit(), trailingStop, reasons, next, plan,
                verdict, replacement, policy.version(), p.quotedAt(), c.now());
    }

    private static String pct(BigDecimal fraction) {
        return fraction.multiply(BigDecimal.valueOf(100)).setScale(1, RoundingMode.HALF_EVEN).stripTrailingZeros()
                .toPlainString() + "%";
    }

    private static String money(BigDecimal value) {
        return "$" + value.setScale(2, RoundingMode.HALF_EVEN).toPlainString();
    }
}
