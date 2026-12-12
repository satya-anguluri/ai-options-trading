package com.aioptionstrading.intelligence;

import com.aioptionstrading.intelligence.research.GroundedResearch;
import com.aioptionstrading.strategy.evaluation.MarketRegime;
import java.math.BigDecimal;
import java.util.List;

/**
 * One ticker in a report.
 *
 * @param executable whether this ticker may be passed on to candidate generation. It never places
 *     an order: candidates still go through deterministic pricing and the Capital Guardian.
 * @param blockers why it is not executable, empty when it is
 * @param evidenceIds the snapshot evidence this brief was built from
 */
public record TickerBrief(String ticker, int rank, double liquidityScore, BigDecimal lastPrice, MarketRegime regime,
        List<String> regimeEvidence, GroundedResearch research, boolean executable, List<String> blockers,
        List<String> evidenceIds) {

    public TickerBrief {
        regimeEvidence = List.copyOf(regimeEvidence);
        blockers = List.copyOf(blockers);
        evidenceIds = List.copyOf(evidenceIds);
    }
}
