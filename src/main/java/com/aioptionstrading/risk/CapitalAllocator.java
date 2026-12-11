package com.aioptionstrading.risk;

import com.aioptionstrading.decision.DecisionType;
import com.aioptionstrading.strategy.evaluation.RankingResult;
import com.aioptionstrading.strategy.evaluation.StrategyEvaluation;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Spreads available capital over ranked strategies, best edge per dollar first, letting the
 * {@link CapitalGuardian} size each one against the portfolio as it would stand after the earlier
 * allocations. Whatever the guardian does not approve stays as cash. With no ranked strategy, or
 * none approved, the plan is no trade.
 */
public final class CapitalAllocator {

    /** Per-strategy facts the ranking does not carry. */
    public record StrategyContext(StressTester.StressResult stress, String sector, String correlationGroup) {
    }

    public record Allocation(StrategyEvaluation evaluation, int quantity, RiskVerdict verdict) {
    }

    public record Skipped(StrategyEvaluation evaluation, RiskVerdict verdict) {
    }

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

    public Plan allocate(RankingResult ranking, Function<StrategyEvaluation, StrategyContext> context,
            RiskState state, KillSwitchState killSwitch, Instant now) {
        List<Allocation> allocations = new ArrayList<>();
        List<Skipped> skipped = new ArrayList<>();
        RiskState working = state;
        BigDecimal committed = BigDecimal.ZERO;
        for (RankingResult.Ranked ranked : ranking.ranked()) {
            StrategyEvaluation e = ranked.evaluation();
            StrategyContext ctx = context.apply(e);
            BigDecimal cashPerUnit = ranked.cashRequired() == null ? BigDecimal.ZERO : ranked.cashRequired();
            TradeProposal proposal = Proposals.open(DecisionType.ENTER, e, maxUnitsPerStrategy, cashPerUnit,
                    ctx.stress(), ctx.sector(), ctx.correlationGroup());
            RiskVerdict verdict = guardian.check(proposal, working, killSwitch, now);
            if (!verdict.approved()) {
                skipped.add(new Skipped(e, verdict));
                continue;
            }
            int q = verdict.approvedQuantity();
            allocations.add(new Allocation(e, q, verdict));
            BigDecimal units = BigDecimal.valueOf(q);
            BigDecimal cash = proposal.cashPerUnit().multiply(units);
            committed = committed.add(cash);
            working = working.withPending(new Exposure(proposal.underlying(),
                    proposal.sector(), proposal.correlationGroup(), proposal.maxLossPerUnit().multiply(units),
                    proposal.deltaPerUnit().multiply(units), proposal.vegaPerUnit().multiply(units),
                    proposal.stressLossPerUnit().multiply(units)), cash);
        }
        return new Plan(allocations, skipped, committed, state.freeCash().subtract(committed));
    }
}
