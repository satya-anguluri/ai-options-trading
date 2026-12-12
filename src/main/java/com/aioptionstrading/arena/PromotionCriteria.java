package com.aioptionstrading.arena;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * What a contestant must show out of sample before it may move on to paper trading. Recorded with
 * every report. There is deliberately no daily profit target: optimizing to one rewards risk taking.
 */
public record PromotionCriteria(String version, int minTrades, double minExpectancyAfterCosts, double maxDrawdown,
        double minSharpe) {

    public PromotionCriteria {
        Objects.requireNonNull(version, "version");
        if (minTrades < 1 || maxDrawdown <= 0 || maxDrawdown > 1) {
            throw new IllegalArgumentException("Promotion criteria out of range");
        }
    }

    public static PromotionCriteria defaults() {
        return new PromotionCriteria("promotion-v1", 30, 0.0, 0.25, 0.5);
    }

    public record Decision(String criteriaVersion, boolean promoteToPaper, List<String> reasons) {
        public Decision {
            reasons = List.copyOf(reasons);
        }
    }

    /** Judged only on out-of-sample results; promotion is to paper trading, never to live. */
    public Decision judge(Metrics outOfSample) {
        List<String> fails = new ArrayList<>();
        if (outOfSample.trades() < minTrades) {
            fails.add(outOfSample.trades() + " out-of-sample trades, fewer than " + minTrades);
        }
        if (outOfSample.expectancyAfterCosts() <= minExpectancyAfterCosts) {
            fails.add("Expectancy after costs " + outOfSample.expectancyAfterCosts() + " is not above "
                    + minExpectancyAfterCosts);
        }
        if (outOfSample.maxDrawdown() > maxDrawdown) {
            fails.add("Drawdown " + outOfSample.maxDrawdown() + " is above " + maxDrawdown);
        }
        if (outOfSample.writtenOff() > 0) {
            fails.add(outOfSample.writtenOff() + " position(s) had no quote to sell into at the end and were "
                    + "written off, so the result does not show they could have been closed");
        }
        if (outOfSample.sharpe() < minSharpe) {
            fails.add("Sharpe " + outOfSample.sharpe() + " is below " + minSharpe);
        }
        return new Decision(version, fails.isEmpty(),
                fails.isEmpty() ? List.of("Meets " + version + " out of sample") : fails);
    }
}
