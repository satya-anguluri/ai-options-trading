package com.aioptionstrading.exit;

import com.aioptionstrading.exit.ExitContext.Thesis;
import com.aioptionstrading.exit.ExitContext.Trend;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Replays a recorded path of close values through the adaptive engine and a fixed-target rule from
 * the same starting position, assuming each proposed sale fills at that step's close value. Whatever
 * is still open at the end is closed at the last value, so both results are fully realized.
 */
public final class ExitReplay {

    /**
     * One step of the path: the close value per unit, the evidence at that time and, when recorded,
     * the short legs' intrinsic and time value then, so a leg that becomes likely to be assigned
     * during the path is seen. Without them the starting short legs are kept.
     */
    public record Step(Instant at, BigDecimal closeValue, Thesis thesis, Trend trend, boolean adverseNews,
            List<ManagedPosition.ShortLeg> shortLegs) {
        public Step {
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(closeValue, "closeValue");
            shortLegs = shortLegs == null ? null : List.copyOf(shortLegs);
        }

        public Step(Instant at, BigDecimal closeValue, Thesis thesis, Trend trend, boolean adverseNews) {
            this(at, closeValue, thesis, trend, adverseNews, null);
        }
    }

    /** A sale made during the replay. */
    public record Sale(Instant at, ExitAction action, int units, BigDecimal closeValue) {
    }

    /** Total realized gain over all units, and the sales that made it. */
    public record Outcome(BigDecimal realizedGain, List<Sale> sales) {
        public Outcome {
            sales = List.copyOf(sales);
        }
    }

    private final AdaptiveExitEngine engine;

    public ExitReplay(AdaptiveExitEngine engine) {
        this.engine = Objects.requireNonNull(engine, "engine");
    }

    public Outcome adaptive(ManagedPosition start, List<Step> path) {
        ManagedPosition position = start;
        ExitState state = null;
        BigDecimal realized = BigDecimal.ZERO;
        List<Sale> sales = new ArrayList<>();
        for (Step step : path) {
            position = at(position, step, position.units());
            ExitContext context = new ExitContext.ContextBuilder(step.at()).thesis(step.thesis()).trend(step.trend())
                    .adverseNews(step.adverseNews()).evidenceAsOf(step.at()).build();
            ExitDecision decision = engine.evaluate(position, context, state);
            state = decision.nextState();
            if (decision.action().trades()) {
                realized = realized.add(position.gainPerUnit().multiply(BigDecimal.valueOf(decision.units())));
                sales.add(new Sale(step.at(), decision.action(), decision.units(), step.closeValue()));
                int left = position.units() - decision.units();
                if (left == 0) {
                    return new Outcome(realized, sales);
                }
                position = at(position, step, left);
            }
        }
        return closeRest(position, path, realized, sales);
    }

    public Outcome fixed(ManagedPosition start, List<Step> path, FixedTargetExit rule) {
        for (Step step : path) {
            BigDecimal gain = step.closeValue().subtract(start.entryValue());
            if (rule.exits(gain)) {
                return new Outcome(gain.multiply(BigDecimal.valueOf(start.units())),
                        List.of(new Sale(step.at(), ExitAction.PROFIT_EXIT, start.units(), step.closeValue())));
            }
        }
        return closeRest(start, path, BigDecimal.ZERO, new ArrayList<>());
    }

    private static Outcome closeRest(ManagedPosition position, List<Step> path, BigDecimal realized, List<Sale> sales) {
        if (path.isEmpty()) {
            return new Outcome(realized, sales);
        }
        Step last = path.get(path.size() - 1);
        BigDecimal gain = last.closeValue().subtract(position.entryValue());
        sales.add(new Sale(last.at(), ExitAction.HOLD, position.units(), last.closeValue()));
        return new Outcome(realized.add(gain.multiply(BigDecimal.valueOf(position.units()))), sales);
    }

    private static ManagedPosition at(ManagedPosition p, Step step, int units) {
        return new ManagedPosition(p.positionId(), p.underlying(), p.sector(), p.correlationGroup(), units,
                p.entryValue(), step.closeValue(), p.maxProfitPerUnit(), p.maxLossPerUnit(), p.expiration(), p.greeks(),
                step.shortLegs() != null ? step.shortLegs() : p.shortLegs(), p.holdings(), step.at());
    }
}
