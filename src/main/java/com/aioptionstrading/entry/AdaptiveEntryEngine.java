package com.aioptionstrading.entry;

import com.aioptionstrading.decision.DecisionType;
import com.aioptionstrading.entry.EntryEvidence.Thesis;
import com.aioptionstrading.entry.EntryEvidence.Trend;
import com.aioptionstrading.common.MarketTime;
import com.aioptionstrading.risk.CapitalGuardian;
import com.aioptionstrading.risk.KillSwitchState;
import com.aioptionstrading.risk.RiskState;
import com.aioptionstrading.risk.RiskVerdict;
import com.aioptionstrading.risk.TradeProposal;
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
 * Decides the first entry of a planned position and every addition after it. The same plan,
 * state, evidence, quote, risk state and kill switch always give the same decision.
 *
 * <p>The first entry needs a valid, freshly checked thesis, a trend that is not against the trade,
 * no adverse news, acceptable volatility and liquidity, enough time to expiration, no invalidation
 * already reached, a plan whose most units fit the position budget at today's prices, and the
 * Capital Guardian's approval of the whole initial size. Otherwise the answer is
 * {@link EntryAction#NO_TRADE}.
 *
 * <p>An addition, once the position is open:
 * <ol>
 *   <li>never acts on stale quotes ({@link EntryAction#HOLD});
 *   <li>closes the position when a deadline passes, when a fresh underlying price crosses a price
 *       boundary, or when a freshly checked thesis is invalidated, even if other evidence is old;
 *   <li>otherwise holds on stale evidence, or when the underlying price is unavailable and the plan
 *       has a price boundary;
 *   <li>is the next planned size, and only while planned additions remain, outside the expiration
 *       and earnings windows, and after the minimum time since the last entry;
 *   <li>is classed against the last entry price as staged, averaging up or averaging down, and must
 *       be a kind the plan allows. Averaging up needs the trend with the trade. Averaging down needs
 *       a thesis re-checked after the last entry, a trend not against the trade, and a loss within
 *       the plan's limit, so a lower price alone never buys more;
 *   <li>is cut to whole units that keep the whole position within its budget and reserved cash,
 *       never exceeding the units already held;
 *   <li>needs a fresh Capital Guardian approval for its own size, which may cut it further.
 * </ol>
 */
public final class AdaptiveEntryEngine {

    private final EntryPolicy policy;
    private final CapitalGuardian guardian;

    public AdaptiveEntryEngine(EntryPolicy policy, CapitalGuardian guardian) {
        this.policy = Objects.requireNonNull(policy, "policy");
        this.guardian = Objects.requireNonNull(guardian, "guardian");
    }

    public EntryPolicy policy() {
        return policy;
    }

    /** The first entry of a plan. */
    public EntryDecision initial(EntryPlan plan, EntryEvidence e, EntryQuote q, RiskState risk,
            KillSwitchState killSwitch) {
        List<String> problems = new ArrayList<>(freshness(e, q));
        if (problems.isEmpty()) {
            if (e.thesis() != Thesis.VALID) {
                problems.add("The thesis is " + e.thesis().name().toLowerCase());
            }
            if (e.trend() == Trend.AGAINST) {
                problems.add("The trend is against the trade");
            }
            if (e.adverseNews()) {
                problems.add("There is adverse news");
            }
            if (!e.volatilityAcceptable()) {
                problems.add("Implied volatility makes buying now poor value");
            }
            if (priceUnknown(plan, e)) {
                problems.add("The underlying price is unavailable, so the plan's price boundary cannot be checked");
            }
            invalidated(plan, e).ifPresent(problems::add);
        }
        if (!q.liquidityAcceptable()) {
            problems.add("Fails liquidity checks");
        }
        if (!q.executionEligible()) {
            problems.add("Strategy is not eligible for execution");
        }
        long days = daysLeft(e, q);
        if (days < plan.minDaysToExpiry()) {
            problems.add(days + " days to expiration is below the plan's " + plan.minDaysToExpiry());
        }
        if (q.maxLossPerUnit() == null) {
            problems.add("Loss is unbounded");
        } else {
            BigDecimal full = q.maxLossPerUnit().multiply(BigDecimal.valueOf(plan.maxUnits()));
            if (full.compareTo(plan.positionBudget()) > 0) {
                problems.add("The plan's " + plan.maxUnits() + " units could lose " + money(full)
                        + ", more than the " + money(plan.positionBudget()) + " budget");
            }
        }
        if (!problems.isEmpty()) {
            return decide(plan, EntryAction.NO_TRADE, null, 0, q, e, problems, null);
        }
        RiskVerdict verdict = guardian.check(proposal(DecisionType.ENTER, plan, q, plan.initialUnits()), risk,
                killSwitch, e.now());
        if (verdict.status() != RiskVerdict.Status.APPROVED) {
            List<String> why = new ArrayList<>();
            why.add(verdict.status() == RiskVerdict.Status.RESIZED
                    ? "The Capital Guardian allows " + verdict.approvedQuantity() + " of the planned "
                            + plan.initialUnits() + " units; the plan must be made smaller"
                    : "The Capital Guardian rejected the entry");
            why.addAll(verdict.reasons());
            return decide(plan, EntryAction.NO_TRADE, null, 0, q, e, why, verdict);
        }
        return decide(plan, EntryAction.ENTER, null, plan.initialUnits(), q, e,
                List.of("Thesis valid, evidence fresh and the whole initial size approved"), verdict);
    }

    /** The next step for an open position: add, hold or exit. */
    public EntryDecision next(EntryPlan plan, EntryState s, EntryEvidence e, EntryQuote q, RiskState risk,
            KillSwitchState killSwitch) {
        Objects.requireNonNull(s, "state");
        if (stale(q.quotedAt(), e.now(), policy.maxQuoteAge())) {
            return hold(plan, q, e, "Quotes from " + q.quotedAt() + " are older than " + policy.maxQuoteAge());
        }
        // A deadline needs no market evidence, so it can close the position on its own.
        var deadline = plan.invalidations().stream()
                .filter(i -> i.type() == Invalidation.Type.DEADLINE && i.triggered(null, e.now()))
                .map(i -> "Invalidated: " + i.description()).findFirst();
        if (deadline.isPresent()) {
            return decide(plan, EntryAction.EXIT, null, s.units(), q, e, List.of(deadline.get()), null);
        }
        // A price boundary is judged only on a fresh underlying price, so an old print never closes it.
        boolean priceFresh = !stale(e.evidenceAsOf(), e.now(), policy.maxEvidenceAge());
        if (priceFresh) {
            var invalid = invalidated(plan, e);
            if (invalid.isPresent()) {
                return decide(plan, EntryAction.EXIT, null, s.units(), q, e, List.of(invalid.get()), null);
            }
        }
        // A freshly checked invalidated thesis closes the position even when other evidence is old.
        if (e.thesis() == Thesis.INVALIDATED && !stale(e.thesisCheckedAt(), e.now(), policy.maxThesisAge())) {
            return decide(plan, EntryAction.EXIT, null, s.units(), q, e, List.of("The thesis is invalidated"), null);
        }
        List<String> stale = freshness(e, q);
        if (!stale.isEmpty()) {
            List<String> why = new ArrayList<>(stale);
            why.add(0, "No addition on stale evidence");
            return decide(plan, EntryAction.HOLD, null, 0, q, e, why, null);
        }
        if (priceUnknown(plan, e)) {
            return hold(plan, q, e, "The underlying price is unavailable, so the plan's price boundary cannot be"
                    + " checked");
        }
        if (s.additionsMade() >= plan.additions().size()) {
            return hold(plan, q, e, "All " + plan.additions().size() + " planned additions are made");
        }
        long days = daysLeft(e, q);
        if (days < plan.minDaysToExpiry()) {
            return hold(plan, q, e, days + " days to expiration is below the plan's " + plan.minDaysToExpiry()
                    + " for additions");
        }
        if (e.earningsBeforeExpiry()) {
            return hold(plan, q, e, "No addition with earnings before expiration");
        }
        Duration since = Duration.between(s.lastEntryAt(), e.now());
        if (since.compareTo(plan.minTimeBetweenEntries()) < 0) {
            return hold(plan, q, e, "Only " + since.toMinutes() + " minutes since the last entry; the plan needs "
                    + plan.minTimeBetweenEntries().toMinutes());
        }
        if (q.unitPrice().signum() <= 0 || s.lastEntryPrice().signum() <= 0) {
            return hold(plan, q, e, "Additions are planned only for strategies bought for a debit");
        }

        BigDecimal move = q.unitPrice().subtract(s.lastEntryPrice()).divide(s.lastEntryPrice(), 6,
                RoundingMode.HALF_EVEN);
        AdditionKind kind = move.compareTo(plan.stepUp()) >= 0 ? AdditionKind.AVERAGE_UP
                : move.compareTo(plan.stepDown().negate()) <= 0 ? AdditionKind.AVERAGE_DOWN : AdditionKind.STAGED;
        if (!plan.allowed().contains(kind)) {
            return hold(plan, q, e, "The plan does not allow " + label(kind));
        }
        List<String> blockers = blockers(kind, plan, s, e, q);
        if (!blockers.isEmpty()) {
            List<String> why = new ArrayList<>();
            why.add("No " + label(kind) + " now");
            why.addAll(blockers);
            return decide(plan, EntryAction.HOLD, null, 0, q, e, why, null);
        }

        int planned = plan.additions().get(s.additionsMade());
        List<String> notes = new ArrayList<>();
        int size = Math.min(planned, s.units());
        if (s.lastFillUnits() < size) {
            // Additions never grow, measured against what actually filled last, not what was planned.
            notes.add("Cut to " + s.lastFillUnits() + " units, the size of the last fill");
            size = s.lastFillUnits();
        }
        if (q.maxLossPerUnit() == null) {
            return hold(plan, q, e, "Loss is unbounded");
        }
        size = fit(size, plan.positionBudget().subtract(s.maxLoss()), q.maxLossPerUnit(),
                "the position's " + money(plan.positionBudget()) + " budget", notes);
        size = fit(size, plan.reservedCash().subtract(s.reservedCashUsed()), q.cashPerUnit(),
                "the " + money(plan.reservedCash()) + " reserved for additions", notes);
        if (size == 0) {
            List<String> why = new ArrayList<>();
            why.add("No room for " + label(kind));
            why.addAll(notes);
            return decide(plan, EntryAction.HOLD, null, 0, q, e, why, null);
        }
        RiskVerdict verdict = guardian.check(proposal(DecisionType.ADD, plan, q, size), risk, killSwitch, e.now());
        if (!verdict.approved()) {
            List<String> why = new ArrayList<>();
            why.add("The Capital Guardian rejected the addition");
            why.addAll(verdict.reasons());
            return decide(plan, EntryAction.HOLD, null, 0, q, e, why, verdict);
        }
        List<String> why = new ArrayList<>();
        why.add(capitalize(label(kind)) + ": addition " + (s.additionsMade() + 1) + " of " + plan.additions().size()
                + ", price " + pct(move) + " from the last entry");
        why.addAll(notes);
        if (verdict.status() == RiskVerdict.Status.RESIZED) {
            why.addAll(verdict.reasons());
        }
        return decide(plan, EntryAction.ADD, kind, verdict.approvedQuantity(), q, e, why, verdict);
    }

    private List<String> blockers(AdditionKind kind, EntryPlan plan, EntryState s, EntryEvidence e, EntryQuote q) {
        List<String> blockers = new ArrayList<>();
        if (e.thesis() != Thesis.VALID) {
            blockers.add("The thesis is " + e.thesis().name().toLowerCase());
        }
        if (e.adverseNews()) {
            blockers.add("There is adverse news");
        }
        if (!e.volatilityAcceptable()) {
            blockers.add("Implied volatility makes buying now poor value");
        }
        if (!q.liquidityAcceptable()) {
            blockers.add("Fails liquidity checks");
        }
        switch (kind) {
            case AVERAGE_UP -> {
                if (e.trend() != Trend.WITH) {
                    blockers.add("The trend is not with the trade");
                }
            }
            case STAGED -> {
                if (e.trend() == Trend.AGAINST) {
                    blockers.add("The trend is against the trade");
                }
            }
            case AVERAGE_DOWN -> {
                if (e.trend() == Trend.AGAINST) {
                    blockers.add("The trend is against the trade");
                }
                if (e.thesisCheckedAt() == null || !e.thesisCheckedAt().isAfter(s.lastEntryAt())) {
                    blockers.add("The thesis has not been re-checked since the last entry; a lower price alone is"
                            + " not a reason to buy");
                }
                BigDecimal loss = s.averageCost().subtract(q.unitPrice()).divide(s.averageCost(), 6,
                        RoundingMode.HALF_EVEN);
                if (loss.compareTo(plan.maxAverageDownLoss()) > 0) {
                    blockers.add("The position is down " + pct(loss) + ", beyond the plan's "
                            + pct(plan.maxAverageDownLoss()) + " limit for averaging down");
                }
            }
            default -> {
            }
        }
        return blockers;
    }

    private List<String> freshness(EntryEvidence e, EntryQuote q) {
        List<String> problems = new ArrayList<>();
        if (stale(q.quotedAt(), e.now(), policy.maxQuoteAge())) {
            problems.add("Quotes from " + q.quotedAt() + " are older than " + policy.maxQuoteAge());
        }
        if (stale(e.evidenceAsOf(), e.now(), policy.maxEvidenceAge())) {
            problems.add("Trend, news and volatility evidence is missing or older than " + policy.maxEvidenceAge());
        }
        if (stale(e.thesisCheckedAt(), e.now(), policy.maxThesisAge())) {
            problems.add("The thesis was not checked within " + policy.maxThesisAge());
        }
        return problems;
    }

    private static boolean priceUnknown(EntryPlan plan, EntryEvidence e) {
        return e.underlyingPrice() == null
                && plan.invalidations().stream().anyMatch(i -> i.type() != Invalidation.Type.DEADLINE);
    }

    private static java.util.Optional<String> invalidated(EntryPlan plan, EntryEvidence e) {
        return plan.invalidations().stream().filter(i -> i.triggered(e.underlyingPrice(), e.now()))
                .map(i -> "Invalidated: " + i.description()).findFirst();
    }

    private static boolean stale(Instant at, Instant now, Duration max) {
        if (at == null) {
            return true;
        }
        Duration age = Duration.between(at, now);
        return age.isNegative() || age.compareTo(max) > 0;
    }

    private static long daysLeft(EntryEvidence e, EntryQuote q) {
        return ChronoUnit.DAYS.between(LocalDate.ofInstant(e.now(), MarketTime.ZONE), q.expiration());
    }

    private static int fit(int size, BigDecimal room, BigDecimal perUnit, String name, List<String> notes) {
        if (perUnit.signum() <= 0) {
            return size;
        }
        int allowed = room.signum() <= 0 ? 0 : room.divide(perUnit, 0, RoundingMode.FLOOR)
                .min(BigDecimal.valueOf(Integer.MAX_VALUE)).intValue();
        if (allowed < size) {
            notes.add("Cut to " + allowed + " units to stay within " + name);
            return allowed;
        }
        return size;
    }

    private static TradeProposal proposal(DecisionType action, EntryPlan plan, EntryQuote q, int units) {
        return new TradeProposal(action, plan.underlying(), plan.sector(), plan.correlationGroup(), units,
                q.maxLossPerUnit(), q.cashPerUnit(), q.deltaPerUnit(), q.vegaPerUnit(), q.stressLossPerUnit(),
                q.liquidityAcceptable(), q.executionEligible(), action == DecisionType.ADD ? plan.positionId() : null);
    }

    private EntryDecision hold(EntryPlan plan, EntryQuote q, EntryEvidence e, String why) {
        return decide(plan, EntryAction.HOLD, null, 0, q, e, List.of(why), null);
    }

    private EntryDecision decide(EntryPlan plan, EntryAction action, AdditionKind kind, int units, EntryQuote q,
            EntryEvidence e, List<String> reasons, RiskVerdict verdict) {
        return new EntryDecision(plan.positionId(), action, kind, units, q.unitPrice(), reasons, verdict,
                plan.strategyVersion(), policy.version(), q.quotedAt(), e.now());
    }

    private static String label(AdditionKind kind) {
        return switch (kind) {
            case STAGED -> "a staged addition";
            case AVERAGE_UP -> "averaging up";
            case AVERAGE_DOWN -> "averaging down";
        };
    }

    private static String capitalize(String s) {
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String pct(BigDecimal fraction) {
        return fraction.multiply(BigDecimal.valueOf(100)).setScale(1, RoundingMode.HALF_EVEN).stripTrailingZeros()
                .toPlainString() + "%";
    }

    private static String money(BigDecimal value) {
        return "$" + value.setScale(2, RoundingMode.HALF_EVEN).toPlainString();
    }
}
