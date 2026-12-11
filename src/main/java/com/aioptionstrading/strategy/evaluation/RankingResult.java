package com.aioptionstrading.strategy.evaluation;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * The outcome of ranking: eligible candidates best first, every rejected candidate with its
 * reasons, and the recommendation. When nothing qualifies the recommendation is no trade, which is
 * a valid, recorded decision rather than an error.
 */
public record RankingResult(List<Ranked> ranked, List<Rejected> rejected, String registryVersion) {

    public record Ranked(StrategyEvaluation evaluation, BigDecimal cashRequired, double regimeFit, double score) {
    }

    public record Rejected(StrategyEvaluation evaluation, List<String> reasons) {
        public Rejected {
            reasons = List.copyOf(reasons);
        }
    }

    public RankingResult {
        ranked = List.copyOf(ranked);
        rejected = List.copyOf(rejected);
    }

    public boolean noTrade() {
        return ranked.isEmpty();
    }

    public Optional<Ranked> best() {
        return ranked.stream().findFirst();
    }
}
