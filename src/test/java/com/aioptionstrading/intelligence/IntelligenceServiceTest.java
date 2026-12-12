package com.aioptionstrading.intelligence;

import static com.aioptionstrading.intelligence.Fixtures.NOW;
import static com.aioptionstrading.intelligence.Fixtures.item;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aioptionstrading.intelligence.discovery.RankedUniverse;
import com.aioptionstrading.intelligence.discovery.UniverseCandidate;
import com.aioptionstrading.intelligence.research.DisabledResearchModel;
import com.aioptionstrading.intelligence.research.GroundedResearchParser;
import com.aioptionstrading.marketdata.SessionClose;
import com.aioptionstrading.strategy.evaluation.MarketRegime;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class IntelligenceServiceTest {

    @Autowired IntelligenceReportRepository reports;
    @Autowired ObjectMapper json;

    private static UnusualWhalesIntelligenceSource.Collected collected(IntelligencePhase phase, LocalDate day,
            String price) {
        List<EvidenceItem> items = new java.util.ArrayList<>(List.of(
                item("SVC:quote", EvidenceItem.Category.QUOTE, "SVC", NOW),
                item("SVC:iv:30", EvidenceItem.Category.IV, "SVC", NOW)));
        Map<String, SessionClose> closes = Map.of();
        if (phase == IntelligencePhase.POST_MARKET) {
            items.add(item("SVC:close", EvidenceItem.Category.CLOSE, "SVC", NOW));
            closes = Map.of("SVC", new SessionClose("SVC", day, new BigDecimal(price), Fixtures.at(NOW)));
        }
        IntelligenceSnapshot s = new IntelligenceSnapshot(phase, day, NOW, items);
        RankedUniverse u = new RankedUniverse("discovery-v1",
                List.of(new RankedUniverse.Ranked(1, "SVC", UniverseCandidate.Kind.ETF, 1.0, List.of())), List.of());
        return new UnusualWhalesIntelligenceSource.Collected(s, u, Map.of("SVC", new TickerInputs("SVC",
                new MarketRegime(MarketRegime.Direction.UNCLEAR, MarketRegime.Volatility.LOW), List.of("r"),
                new BigDecimal(price))), closes);
    }

    @Test
    void storesEachReportWithItsSnapshotAndReviewsAgainstThePlan() {
        LocalDate day = LocalDate.of(2031, 3, 3);
        UnusualWhalesIntelligenceSource source = mock(UnusualWhalesIntelligenceSource.class);
        when(source.collect(eq(IntelligencePhase.PRE_MARKET), any(), any())).thenReturn(
                collected(IntelligencePhase.PRE_MARKET, day, "100"));
        when(source.collect(eq(IntelligencePhase.POST_MARKET), any(), any())).thenReturn(
                collected(IntelligencePhase.POST_MARKET, day, "101"));
        IntelligenceService service = new IntelligenceService(source, new IntelligenceEngine(
                IntelligencePolicy.defaults(), new DisabledResearchModel(), new GroundedResearchParser(json)), reports,
                json, Clock.fixed(NOW.atZone(ZoneOffset.UTC).withYear(2031).withMonth(3).withDayOfMonth(3).toInstant(),
                        ZoneOffset.UTC));

        IntelligenceReport plan = service.run(IntelligencePhase.PRE_MARKET);
        assertThat(plan.executable()).extracting(TickerBrief::ticker).containsExactly("SVC");
        assertThat(service.latest(day, IntelligencePhase.PRE_MARKET)).contains(plan);

        IntelligenceReport review = service.run(IntelligencePhase.POST_MARKET);
        verify(source).collect(IntelligencePhase.PRE_MARKET, day, Set.of());
        verify(source).collect(IntelligencePhase.POST_MARKET, day, Set.of("SVC"));
        assertThat(review.executable()).isEmpty();
        assertThat(review.reviews()).singleElement().satisfies(r -> {
            assertThat(r.outcome()).isEqualTo(PlanReview.Outcome.NO_STANCE);
            assertThat(r.movePct()).isEqualByComparingTo("0.01");
        });

        IntelligenceReportRecord stored = reports.findFirstByTradingDateAndPhaseOrderByIdDesc(day,
                IntelligencePhase.PRE_MARKET).orElseThrow();
        assertThat(service.snapshot(stored.getId())).hasValueSatisfying(s ->
                assertThat(s.sha256()).isEqualTo(stored.getSnapshotSha256()));
    }
}
