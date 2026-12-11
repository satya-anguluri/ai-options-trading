package com.aioptionstrading.risk;

import com.aioptionstrading.decision.DecisionType;
import com.aioptionstrading.strategy.evaluation.Leg;
import com.aioptionstrading.strategy.evaluation.RankingResult;
import com.aioptionstrading.strategy.evaluation.StrategyEvaluation;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Spreads available capital over ranked strategies, best edge per dollar first, letting the
 * {@link CapitalGuardian} size each one against the portfolio as it would stand after the earlier
 * allocations. Whatever the guardian does not approve stays as cash. With no ranked strategy, or
 * none approved, the plan is no trade.
 *
 * <p>A strategy built on shares already held (a covered call, collar or protective put) needs
 * those shares for every unit. Each such allocation uses up the free shares in that underlying, so
 * one lot is never counted as covering two contracts.
 */
public final class CapitalAllocator {

    /** Per-strategy facts the ranking does not carry. */
    public record StrategyContext(StressTester.StressResult stress, String sector, String correlationGroup) {
    }

    public record Allocation(StrategyEvaluation evaluation, int quantity, RiskVerdict verdict) {
    }

    public record Skipped(StrategyEvaluation evaluation, RiskVerdict verdict) {
    }

    /** {@code cashUnused} is {@code null} when the risk state is unknown. */
    public record Plan(List<Allocation> allocations, List<Skipped> skipped, BigDecimal cashCommitted,
            BigDecimal cashUnused) {

        public Plan {
            allocations = List.copyOf(allocations);
            skipped = List.copyOf(skipped);
        }

        public boolean noTrade() {
            return allocations.isEmpty();
        }
    }

    private final CapitalGuardian guardian;
    private final int maxUnitsPerStrategy;

    public CapitalAllocator(CapitalGuardian guardian, int maxUnitsPerStrategy) {
        this.guardian = Objects.requireNonNull(guardian, "guardian");
        if (maxUnitsPerStrategy <= 0) {
            throw new IllegalArgumentException("maxUnitsPerStrategy must be positive");
        }
        this.maxUnitsPerStrategy = maxUnitsPerStrategy;
    }

    /** Allocates with no held shares available, so strategies built on held shares are skipped. */
    public Plan allocate(RankingResult ranking, Function<StrategyEvaluation, StrategyContext> context,
            RiskState state, KillSwitchState killSwitch, Instant now) {
        return allocate(ranking, context, state, killSwitch, now, Map.of());
    }

    /**
     * @param freeShares shares held per underlying that no short call already covers and no other
     *     order has claimed
     */
    public Plan allocate(RankingResult ranking, Function<StrategyEvaluation, StrategyContext> context,
            RiskState state, KillSwitchState killSwitch, Instant now, Map<String, Long> freeShares) {
        List<Allocation> allocations = new ArrayList<>();
        List<Skipped> skipped = new ArrayList<>();
        Map<String, Long> sharesLeft = new HashMap<>(freeShares);
        RiskState working = state;
        BigDecimal committed = BigDecimal.ZERO;
        for (RankingResult.Ranked ranked : ranking.ranked()) {
            StrategyEvaluation e = ranked.evaluation();
            String underlying = e.candidate().underlying();
            int units = maxUnitsPerStrategy;
            long sharesPerUnit = 0;
            if (e.candidate().usesHeldShares()) {
                sharesPerUnit = e.candidate().legs().stream().filter(Leg::isStock)
                        .mapToLong(l -> Math.abs(l.signedUnits())).sum();
                long lots = sharesPerUnit == 0 ? units : sharesLeft.getOrDefault(underlying, 0L) / sharesPerUnit;
                if (lots == 0) {
                    skipped.add(new Skipped(e, new RiskVerdict(RiskVerdict.Status.REJECTED, units, 0,
                            List.of("No free shares of " + underlying + " left to build it on"),
                            guardian.policy().version(), killSwitch, now)));
                    continue;
                }
                units = (int) Math.min(units, lots);
            }
            StrategyContext ctx = context.apply(e);
            BigDecimal cashPerUnit = ranked.cashRequired() == null ? BigDecimal.ZERO : ranked.cashRequired();
            TradeProposal proposal = Proposals.open(DecisionType.ENTER, e, units, cashPerUnit,
                    ctx.stress(), ctx.sector(), ctx.correlationGroup());
            RiskVerdict verdict = guardian.check(proposal, working, killSwitch, now);
            if (!verdict.approved()) {
                skipped.add(new Skipped(e, verdict));
                continue;
            }
            int q = verdict.approvedQuantity();
            allocations.add(new Allocation(e, q, verdict));
            if (sharesPerUnit > 0) {
                sharesLeft.merge(underlying, -q * sharesPerUnit, Long::sum);
            }
            BigDecimal filled = BigDecimal.valueOf(q);
            BigDecimal cash = proposal.cashPerUnit().multiply(filled);
            committed = committed.add(cash);
            working = working.withPending(new Exposure(proposal.underlying(),
                    proposal.sector(), proposal.correlationGroup(), proposal.maxLossPerUnit().multiply(filled),
                    proposal.deltaPerUnit().multiply(filled), proposal.vegaPerUnit().multiply(filled),
                    proposal.stressLossPerUnit().multiply(filled)), cash);
        }
        // With unknown state the guardian rejects everything; there is no cash figure to report.
        BigDecimal unused = state == null ? null : state.freeCash().subtract(committed);
        return new Plan(allocations, skipped, committed, unused);
    }
}
