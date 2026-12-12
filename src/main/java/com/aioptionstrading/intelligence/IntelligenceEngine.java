package com.aioptionstrading.intelligence;

import com.aioptionstrading.intelligence.discovery.RankedUniverse;
import com.aioptionstrading.intelligence.research.GroundedResearch;
import com.aioptionstrading.intelligence.research.GroundedResearchParser;
import com.aioptionstrading.intelligence.research.ResearchModel;
import com.aioptionstrading.intelligence.research.ResearchPrompt;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Builds a report from a snapshot. Pure apart from the research model call: the same snapshot,
 * universe, inputs and model replies always give the same report.
 */
public final class IntelligenceEngine {

    private static final Logger log = LoggerFactory.getLogger(IntelligenceEngine.class);
    /** A NEUTRAL plan agrees with the close when the move is within this fraction. */
    private static final BigDecimal NEUTRAL_BAND = new BigDecimal("0.01");

    private final IntelligencePolicy policy;
    private final ResearchModel model;
    private final GroundedResearchParser parser;

    public IntelligenceEngine(IntelligencePolicy policy, ResearchModel model, GroundedResearchParser parser) {
        this.policy = policy;
        this.model = model;
        this.parser = parser;
    }

    public IntelligenceReport build(IntelligenceSnapshot snapshot, RankedUniverse universe,
            Map<String, TickerInputs> inputs, IntelligenceReport plan) {
        List<TickerBrief> briefs = new ArrayList<>();
        for (RankedUniverse.Ranked r : universe.included()) {
            List<EvidenceItem> evidence = new ArrayList<>(snapshot.forTicker(r.ticker()));
            evidence.addAll(snapshot.marketWide());
            TickerInputs in = inputs.get(r.ticker());
            List<String> blockers = blockers(snapshot, r.ticker(), in);
            briefs.add(new TickerBrief(r.ticker(), r.rank(), r.score(), in == null ? null : in.lastPrice(),
                    in == null ? null : in.regime(), in == null ? List.of() : in.regimeEvidence(),
                    research(snapshot.phase(), r.ticker(), evidence), blockers.isEmpty(), blockers,
                    evidence.stream().map(EvidenceItem::id).toList()));
        }
        List<PlanReview> reviews = snapshot.phase() == IntelligencePhase.POST_MARKET && plan != null
                ? review(plan, inputs) : List.of();
        return new IntelligenceReport(snapshot.phase(), snapshot.tradingDate(), snapshot.takenAt(), policy.version(),
                model.modelId(), snapshot.sha256(), universe, briefs,
                snapshot.marketWide().stream().map(EvidenceItem::id).toList(), reviews);
    }

    private List<String> blockers(IntelligenceSnapshot snapshot, String ticker, TickerInputs in) {
        List<String> blockers = new ArrayList<>();
        if (snapshot.phase() == IntelligencePhase.POST_MARKET) {
            blockers.add("Post-market reviews are never executable");
        }
        if (in == null) {
            blockers.add("No deterministic read for " + ticker);
        }
        for (EvidenceItem.Category required : policy.required()) {
            List<EvidenceItem> items = snapshot.forTicker(ticker).stream()
                    .filter(i -> i.category() == required).toList();
            if (items.isEmpty()) {
                blockers.add("Missing " + required.name().toLowerCase().replace('_', ' ') + " evidence");
                continue;
            }
            Duration maxAge = policy.maxAge(required, snapshot.phase());
            if (maxAge != null && items.stream().allMatch(i -> i.provenance().isStaleAt(snapshot.takenAt(), maxAge))) {
                blockers.add(required.name().toLowerCase().replace('_', ' ') + " evidence is older than "
                        + maxAge.toMinutes() + " minutes or undated");
            }
        }
        return blockers;
    }

    private GroundedResearch research(IntelligencePhase phase, String ticker, List<EvidenceItem> evidence) {
        if (!model.available()) {
            return GroundedResearch.unavailable(model.modelId(), "No research model is configured");
        }
        try {
            String raw = model.complete(ResearchPrompt.forTicker(phase, ticker, evidence));
            return parser.parse(model.modelId(), raw, evidence);
        } catch (RuntimeException e) {
            log.warn("Research for {} failed: {}", ticker, e.getClass().getSimpleName());
            return GroundedResearch.unavailable(model.modelId(), "The research model failed for this ticker");
        }
    }

    private static List<PlanReview> review(IntelligenceReport plan, Map<String, TickerInputs> inputs) {
        List<PlanReview> reviews = new ArrayList<>();
        for (TickerBrief b : plan.briefs()) {
            GroundedResearch.Stance stance = b.research() == null ? GroundedResearch.Stance.NONE : b.research().stance();
            TickerInputs close = inputs.get(b.ticker());
            BigDecimal closePrice = close == null ? null : close.lastPrice();
            BigDecimal move = null;
            PlanReview.Outcome outcome;
            if (b.lastPrice() == null || b.lastPrice().signum() <= 0 || closePrice == null) {
                outcome = PlanReview.Outcome.UNKNOWN;
            } else {
                move = closePrice.subtract(b.lastPrice()).divide(b.lastPrice(), 6, RoundingMode.HALF_UP);
                outcome = switch (stance) {
                    case NONE -> PlanReview.Outcome.NO_STANCE;
                    case BULLISH -> move.signum() > 0 ? PlanReview.Outcome.AGREED : PlanReview.Outcome.DISAGREED;
                    case BEARISH -> move.signum() < 0 ? PlanReview.Outcome.AGREED : PlanReview.Outcome.DISAGREED;
                    case NEUTRAL -> move.abs().compareTo(NEUTRAL_BAND) <= 0 ? PlanReview.Outcome.AGREED
                            : PlanReview.Outcome.DISAGREED;
                };
            }
            reviews.add(new PlanReview(b.ticker(), stance, b.lastPrice(), closePrice, move, outcome));
        }
        return reviews;
    }
}
