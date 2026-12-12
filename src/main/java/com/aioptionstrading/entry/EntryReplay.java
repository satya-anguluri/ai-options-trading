package com.aioptionstrading.entry;

import com.aioptionstrading.risk.KillSwitchState;
import com.aioptionstrading.risk.RiskState;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Replays a recorded path through the entry engine and through a single entry of the same most
 * units at the first price, assuming every proposed order fills at that step's unit price. Both
 * are valued at the last step, or at the price where the engine closed the position.
 */
public final class EntryReplay {

    /** One step: the quote and evidence at that time. */
    public record Step(EntryQuote quote, EntryEvidence evidence) {
        public Step {
            Objects.requireNonNull(quote, "quote");
            Objects.requireNonNull(evidence, "evidence");
        }
    }

    /** Units bought, what they cost, what they were worth at the end, and every engine action. */
    public record Outcome(int units, BigDecimal costBasis, BigDecimal endValue, boolean exited,
            List<EntryDecision> trades) {
        public Outcome {
            trades = List.copyOf(trades);
        }

        public BigDecimal gain() {
            return endValue.subtract(costBasis);
        }

        public BigDecimal averageCost() {
            return units == 0 ? BigDecimal.ZERO : costBasis.divide(BigDecimal.valueOf(units), 4, RoundingMode.HALF_EVEN);
        }
    }

    private final AdaptiveEntryEngine engine;
    private final Function<Instant, RiskState> risk;

    /** @param risk the account's risk state at each step's time */
    public EntryReplay(AdaptiveEntryEngine engine, Function<Instant, RiskState> risk) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.risk = Objects.requireNonNull(risk, "risk");
    }

    public Outcome adaptive(EntryPlan plan, List<Step> path) {
        EntryState state = null;
        List<EntryDecision> trades = new ArrayList<>();
        for (Step step : path) {
            RiskState riskNow = risk.apply(step.evidence().now());
            if (state == null) {
                EntryDecision d = engine.initial(plan, step.evidence(), step.quote(), riskNow, KillSwitchState.ACTIVE);
                if (d.action() == EntryAction.ENTER) {
                    trades.add(d);
                    state = EntryState.initial(d.units(), step.quote(), step.evidence().now());
                }
                continue;
            }
            EntryDecision d = engine.next(plan, state, step.evidence(), step.quote(), riskNow, KillSwitchState.ACTIVE);
            if (d.action() == EntryAction.ADD) {
                trades.add(d);
                state = state.add(d.units(), step.quote(), step.evidence().now());
            } else if (d.action() == EntryAction.EXIT) {
                trades.add(d);
                return new Outcome(state.units(), state.costBasis(), value(step, state.units()), true, trades);
            }
        }
        if (state == null) {
            return new Outcome(0, BigDecimal.ZERO, BigDecimal.ZERO, false, trades);
        }
        return new Outcome(state.units(), state.costBasis(), value(path.get(path.size() - 1), state.units()), false,
                trades);
    }

    public Outcome single(EntryPlan plan, List<Step> path) {
        if (path.isEmpty()) {
            return new Outcome(0, BigDecimal.ZERO, BigDecimal.ZERO, false, List.of());
        }
        int units = plan.maxUnits();
        BigDecimal cost = path.get(0).quote().unitPrice().multiply(BigDecimal.valueOf(units));
        return new Outcome(units, cost, value(path.get(path.size() - 1), units), false, List.of());
    }

    private static BigDecimal value(Step step, int units) {
        return step.quote().unitPrice().multiply(BigDecimal.valueOf(units));
    }
}
