package com.aioptionstrading.intelligence;

import static com.aioptionstrading.intelligence.Fixtures.NOW;
import static com.aioptionstrading.intelligence.Fixtures.item;
import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.intelligence.discovery.RankedUniverse;
import com.aioptionstrading.intelligence.discovery.UniverseCandidate;
import com.aioptionstrading.intelligence.research.DisabledResearchModel;
import com.aioptionstrading.intelligence.research.GroundedResearch;
import com.aioptionstrading.intelligence.research.GroundedResearchParser;
import com.aioptionstrading.intelligence.research.ResearchModel;
import com.aioptionstrading.intelligence.research.ResearchModelException;
import com.aioptionstrading.intelligence.research.ResearchPrompt;
import com.aioptionstrading.marketdata.SessionClose;
import com.aioptionstrading.strategy.evaluation.MarketRegime;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class IntelligenceEngineTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 11);
    private static final MarketRegime REGIME = new MarketRegime(MarketRegime.Direction.UNCLEAR,
            MarketRegime.Volatility.NORMAL);

    private static RankedUniverse universe(String... tickers) {
        List<RankedUniverse.Ranked> ranked = new ArrayList<>();
        for (int i = 0; i < tickers.length; i++) {
            ranked.add(new RankedUniverse.Ranked(i + 1, tickers[i], UniverseCandidate.Kind.STOCK, 1.0 - i * 0.1,
                    List.of()));
        }
        return new RankedUniverse("discovery-v1", ranked, List.of());
    }

    private static TickerInputs in(String t, String price) {
        return new TickerInputs(t, REGIME, List.of("flow read"), new BigDecimal(price));
    }

    private static ResearchModel model(Function<ResearchPrompt, String> reply) {
        return new ResearchModel() {
            @Override
            public String modelId() {
                return "fake-1";
            }

            @Override
            public boolean available() {
                return true;
            }

            @Override
            public String complete(ResearchPrompt prompt) {
                return reply.apply(prompt);
            }
        };
    }

    private static IntelligenceEngine engine(ResearchModel model) {
        return new IntelligenceEngine(IntelligencePolicy.defaults(), model, new GroundedResearchParser(new ObjectMapper()));
    }

    @Test
    void freshCompleteEvidenceIsExecutableAndStaleOrMissingIsNot() {
        IntelligenceSnapshot s = new IntelligenceSnapshot(IntelligencePhase.INTRADAY, DAY, NOW, List.of(
                item("FRESH:quote", EvidenceItem.Category.QUOTE, "FRESH", NOW.minusSeconds(60)),
                item("FRESH:iv:30", EvidenceItem.Category.IV, "FRESH", NOW.minus(Duration.ofDays(1))),
                item("STALE:quote", EvidenceItem.Category.QUOTE, "STALE", NOW.minus(Duration.ofMinutes(40))),
                item("STALE:iv:30", EvidenceItem.Category.IV, "STALE", NOW.minus(Duration.ofDays(1))),
                item("NOIV:quote", EvidenceItem.Category.QUOTE, "NOIV", NOW.minusSeconds(60)),
                item("UNDATED:quote", EvidenceItem.Category.QUOTE, "UNDATED", null),
                item("UNDATED:iv:30", EvidenceItem.Category.IV, "UNDATED", NOW)));
        IntelligenceReport r = engine(new DisabledResearchModel()).build(s, universe("FRESH", "STALE", "NOIV", "UNDATED"),
                Map.of("FRESH", in("FRESH", "10"), "STALE", in("STALE", "10"), "NOIV", in("NOIV", "10"),
                        "UNDATED", in("UNDATED", "10")), null);

        assertThat(r.executable()).extracting(TickerBrief::ticker).containsExactly("FRESH");
        assertThat(r.briefs().get(1).blockers()).anyMatch(b -> b.contains("quote evidence is older"));
        assertThat(r.briefs().get(2).blockers()).contains("Missing iv evidence");
        assertThat(r.briefs().get(3).blockers()).anyMatch(b -> b.contains("undated"));
        assertThat(r.snapshotSha256()).isEqualTo(s.sha256());
        assertThat(r.briefs().get(0).research().status()).isEqualTo(GroundedResearch.Status.UNAVAILABLE);
    }

    @Test
    void preMarketAllowsAnOvernightPriceButNotAWeekOldOne() {
        IntelligenceSnapshot s = new IntelligenceSnapshot(IntelligencePhase.PRE_MARKET, DAY, NOW, List.of(
                item("A:quote", EvidenceItem.Category.QUOTE, "A", NOW.minus(Duration.ofHours(17))),
                item("A:iv:30", EvidenceItem.Category.IV, "A", NOW.minus(Duration.ofHours(17))),
                item("B:quote", EvidenceItem.Category.QUOTE, "B", NOW.minus(Duration.ofDays(7))),
                item("B:iv:30", EvidenceItem.Category.IV, "B", NOW.minus(Duration.ofHours(17)))));
        IntelligenceReport r = engine(new DisabledResearchModel()).build(s, universe("A", "B"),
                Map.of("A", in("A", "1"), "B", in("B", "1")), null);
        assertThat(r.executable()).extracting(TickerBrief::ticker).containsExactly("A");
    }

    @Test
    void researchIsGroundedInTheSnapshotAndFailuresAreReportedNotThrown() {
        IntelligenceSnapshot s = new IntelligenceSnapshot(IntelligencePhase.PRE_MARKET, DAY, NOW, List.of(
                item("A:quote", EvidenceItem.Category.QUOTE, "A", NOW),
                item("A:iv:30", EvidenceItem.Category.IV, "A", NOW),
                item("event:cpi", EvidenceItem.Category.ECONOMIC_EVENT, null, NOW),
                item("B:quote", EvidenceItem.Category.QUOTE, "B", NOW)));
        ResearchModel m = model(p -> {
            if (p.user().contains("Ticker: B")) {
                throw new ResearchModelException("timeout");
            }
            assertThat(p.user()).contains("[A:quote]", "[event:cpi]").doesNotContain("B:quote");
            return """
                    {"stance":"NEUTRAL","confidence":0.5,"claims":[{"text":"CPI today","sources":["event:cpi"],
                     "confidence":0.5}],"invalidationConditions":["CPI surprise above 0.3%"]}""";
        });
        IntelligenceReport r = engine(m).build(s, universe("A", "B"), Map.of("A", in("A", "1"), "B", in("B", "1")), null);
        assertThat(r.briefs().get(0).research().stance()).isEqualTo(GroundedResearch.Stance.NEUTRAL);
        assertThat(r.briefs().get(0).research().modelId()).isEqualTo("fake-1");
        assertThat(r.briefs().get(1).research().status()).isEqualTo(GroundedResearch.Status.UNAVAILABLE);
        assertThat(r.marketWide()).containsExactly("event:cpi");
        assertThat(r.researchModelId()).isEqualTo("fake-1");
    }

    @Test
    void postMarketReviewsThePlanAndIsNeverExecutable() {
        GroundedResearch bull = new GroundedResearch(GroundedResearch.Status.GROUNDED, "m",
                GroundedResearch.Stance.BULLISH, 0.5, null, List.of(), List.of(), List.of("x"), List.of());
        GroundedResearch bear = new GroundedResearch(GroundedResearch.Status.GROUNDED, "m",
                GroundedResearch.Stance.BEARISH, 0.5, null, List.of(), List.of(), List.of("x"), List.of());
        GroundedResearch neutral = new GroundedResearch(GroundedResearch.Status.GROUNDED, "m",
                GroundedResearch.Stance.NEUTRAL, 0.5, null, List.of(), List.of(), List.of("x"), List.of());
        IntelligenceReport plan = new IntelligenceReport(IntelligencePhase.PRE_MARKET, DAY, NOW, "v", "m", "h",
                universe("UP", "DOWN", "FLAT", "NONE", "GONE"), List.of(
                        brief("UP", "100", bull), brief("DOWN", "100", bull), brief("FLAT", "100", neutral),
                        brief("NONE", "100", GroundedResearch.unavailable("m", "x")), brief("GONE", "100", bear)),
                List.of(), List.of());
        IntelligenceSnapshot close = new IntelligenceSnapshot(IntelligencePhase.POST_MARKET, DAY,
                NOW.plus(Duration.ofHours(7)), List.of(
                        item("UP:quote", EvidenceItem.Category.QUOTE, "UP", NOW.plus(Duration.ofHours(7))),
                        item("UP:iv:30", EvidenceItem.Category.IV, "UP", NOW),
                        item("UP:close", EvidenceItem.Category.CLOSE, "UP", NOW),
                        item("DOWN:close", EvidenceItem.Category.CLOSE, "DOWN", NOW),
                        item("FLAT:close", EvidenceItem.Category.CLOSE, "FLAT", NOW),
                        item("NONE:close", EvidenceItem.Category.CLOSE, "NONE", NOW)));
        // Only UP is ranked tonight; the others dropped out but are still graded on their closes.
        IntelligenceReport r = engine(new DisabledResearchModel()).build(close, universe("UP"),
                Map.of("UP", in("UP", "130")), Map.of("UP", close("UP", DAY, "102"), "DOWN", close("DOWN", DAY, "97"),
                        "FLAT", close("FLAT", DAY, "100.5"), "NONE", close("NONE", DAY, "105")),
                plan);

        assertThat(r.executable()).isEmpty();
        assertThat(r.briefs().get(0).blockers()).contains("Post-market reviews are never executable");
        assertThat(r.reviews()).extracting(PlanReview::outcome).containsExactly(PlanReview.Outcome.AGREED,
                PlanReview.Outcome.DISAGREED, PlanReview.Outcome.AGREED, PlanReview.Outcome.NO_STANCE,
                PlanReview.Outcome.UNKNOWN);
        assertThat(r.reviews().get(0).movePct()).isEqualByComparingTo("0.02");
    }

    @Test
    void theReviewUsesTheRegularSessionCloseNeverALateTradeOrAnotherDaysClose() {
        GroundedResearch bull = new GroundedResearch(GroundedResearch.Status.GROUNDED, "m",
                GroundedResearch.Stance.BULLISH, 0.5, null, List.of(), List.of(), List.of("x"), List.of());
        IntelligenceReport plan = new IntelligenceReport(IntelligencePhase.PRE_MARKET, DAY, NOW, "v", "m", "h",
                universe("AH", "OLD", "UNSEEN", "NOCLOSE"), List.of(brief("AH", "100", bull), brief("OLD", "100", bull),
                        brief("UNSEEN", "100", bull), brief("NOCLOSE", "100", bull)), List.of(), List.of());
        IntelligenceSnapshot s = new IntelligenceSnapshot(IntelligencePhase.POST_MARKET, DAY,
                NOW.plus(Duration.ofHours(7)), List.of(
                        item("AH:close", EvidenceItem.Category.CLOSE, "AH", NOW),
                        item("OLD:close", EvidenceItem.Category.CLOSE, "OLD", NOW)));
        // AH closed up at 101 and then fell to 95 after hours: the latest trade must not grade the plan.
        IntelligenceReport r = engine(new DisabledResearchModel()).build(s, universe("AH"),
                Map.of("AH", in("AH", "95")), Map.of("AH", close("AH", DAY, "101"),
                        "OLD", close("OLD", DAY.minusDays(1), "110"), "UNSEEN", close("UNSEEN", DAY, "110")),
                plan);

        assertThat(r.reviews()).extracting(PlanReview::outcome).containsExactly(PlanReview.Outcome.AGREED,
                PlanReview.Outcome.UNKNOWN, PlanReview.Outcome.UNKNOWN, PlanReview.Outcome.UNKNOWN);
        assertThat(r.reviews().get(0).closePrice()).isEqualByComparingTo("101");
    }

    @Test
    void aBriefWithoutAUsablePriceIsNotExecutable() {
        IntelligenceSnapshot s = new IntelligenceSnapshot(IntelligencePhase.INTRADAY, DAY, NOW, List.of(
                item("NOPRICE:quote", EvidenceItem.Category.QUOTE, "NOPRICE", NOW),
                item("NOPRICE:iv:30", EvidenceItem.Category.IV, "NOPRICE", NOW),
                item("ZERO:quote", EvidenceItem.Category.QUOTE, "ZERO", NOW),
                item("ZERO:iv:30", EvidenceItem.Category.IV, "ZERO", NOW)));
        IntelligenceReport r = engine(new DisabledResearchModel()).build(s, universe("NOPRICE", "ZERO"),
                Map.of("NOPRICE", new TickerInputs("NOPRICE", REGIME, List.of(), null), "ZERO", in("ZERO", "0")), null);

        assertThat(r.executable()).isEmpty();
        assertThat(r.briefs().get(0).blockers()).contains("No usable price for NOPRICE");
        assertThat(r.briefs().get(1).blockers()).contains("No usable price for ZERO");
    }

    private static SessionClose close(String t, LocalDate day, String price) {
        return new SessionClose(t, day, new BigDecimal(price), Fixtures.at(NOW));
    }

    private static TickerBrief brief(String t, String price, GroundedResearch research) {
        return new TickerBrief(t, 1, 1, new BigDecimal(price), REGIME, List.of(), research, true, List.of(), List.of());
    }
}
