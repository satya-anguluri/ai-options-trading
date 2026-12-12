package com.aioptionstrading.intelligence;

import com.aioptionstrading.intelligence.discovery.RankedUniverse;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * A pre-market plan, intraday update or post-market review.
 *
 * @param snapshotSha256 the hash of the exact evidence this report used
 * @param marketWide market-wide evidence ids (events, tide) shown alongside the briefs
 * @param reviews post-market only: how the day's plan held up
 */
public record IntelligenceReport(IntelligencePhase phase, LocalDate tradingDate, Instant generatedAt,
        String policyVersion, String researchModelId, String snapshotSha256, RankedUniverse universe,
        List<TickerBrief> briefs, List<String> marketWide, List<PlanReview> reviews) {

    public IntelligenceReport {
        briefs = List.copyOf(briefs);
        marketWide = List.copyOf(marketWide);
        reviews = List.copyOf(reviews);
    }

    public List<TickerBrief> executable() {
        return briefs.stream().filter(TickerBrief::executable).toList();
    }
}
