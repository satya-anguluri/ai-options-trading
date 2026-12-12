package com.aioptionstrading.intelligence;

import com.aioptionstrading.intelligence.discovery.RankedUniverse;
import com.aioptionstrading.intelligence.research.GroundedResearch;
import com.aioptionstrading.intelligence.research.GroundedResearchParser;
import com.aioptionstrading.intelligence.research.ResearchModel;
import com.aioptionstrading.intelligence.research.ResearchPrompt;
import com.aioptionstrading.marketdata.SessionClose;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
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
        return build(snapshot, universe, inputs, Map.of(), plan);
    }

    /**
     * @param closes regular-session closes the post-market review grades the plan against; a close
     *     counts only when the snapshot holds it as evidence for the same trading date
     */
    public IntelligenceReport build(IntelligenceSnapshot snapshot, RankedUniverse universe,
            Map<String, TickerInputs> inputs, Map<String, SessionClose> closes, IntelligenceReport plan) {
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
                ? review(plan, snapshot, closes) : List.of();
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
        } else if (in.lastPrice() == null || in.lastPrice().signum() <= 0) {
            blockers.add("No usable price for " + ticker);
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

    /**
     * Grades each planned stance against the regular-session close. A latest trade is never used,
     * because after the bell it can be an after-hours print; a close from another day, or one that is
     * not in the snapshot, leaves the outcome UNKNOWN.
     */
    private static List<PlanReview> review(IntelligenceReport plan, IntelligenceSnapshot snapshot,
            Map<String, SessionClose> closes) {
        Set<String> evidenced = snapshot.items().stream().filter(i -> i.category() == EvidenceItem.Category.CLOSE)
                .map(EvidenceItem::id).collect(Collectors.toSet());
        List<PlanReview> reviews = new ArrayList<>();
        for (TickerBrief b : plan.briefs()) {
            GroundedResearch.Stance stance = b.research() == null ? GroundedResearch.Stance.NONE : b.research().stance();
            SessionClose close = closes.get(b.ticker());
            BigDecimal closePrice = close != null && snapshot.tradingDate().equals(close.tradingDate())
                    && plan.tradingDate().equals(close.tradingDate()) && evidenced.contains(b.ticker() + ":close")
                    && close.close() != null && close.close().signum() > 0 ? close.close() : null;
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
