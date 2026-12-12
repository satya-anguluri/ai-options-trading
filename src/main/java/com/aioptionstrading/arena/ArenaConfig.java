package com.aioptionstrading.arena;

import java.util.List;
import java.util.Objects;

/**
 * One arena run's settings. Part of the run key, so changing any of them makes a new run.
 *
 * @param trainDays trading days used to choose entry and exit styles
 * @param testDays trading days the choice is then tested on, unseen
 */
public record ArenaConfig(List<ArenaPortfolio> portfolios, List<Simulator.Scenario> scenarios, Assumptions assumptions,
        int trainDays, int testDays, int minTrainTrades, PromotionCriteria promotion) {

    public ArenaConfig {
        portfolios = List.copyOf(portfolios);
        scenarios = List.copyOf(scenarios);
        Objects.requireNonNull(assumptions, "assumptions");
        Objects.requireNonNull(promotion, "promotion");
        if (trainDays < 20 || testDays < 5 || minTrainTrades < 1) {
            throw new IllegalArgumentException("Need at least 20 training days, 5 test days and 1 training trade");
        }
    }

    /** All five portfolios at $5,000 and $15,000, fixed and reinvesting, a 120/40 day walk-forward. */
    public static ArenaConfig defaults() {
        return new ArenaConfig(List.of(ArenaPortfolio.values()), List.of(
                new Simulator.Scenario(5_000, CapitalMode.FIXED), new Simulator.Scenario(5_000, CapitalMode.REINVEST),
                new Simulator.Scenario(15_000, CapitalMode.FIXED), new Simulator.Scenario(15_000, CapitalMode.REINVEST)),
                Assumptions.defaults(), 120, 40, 5, PromotionCriteria.defaults());
    }
}
