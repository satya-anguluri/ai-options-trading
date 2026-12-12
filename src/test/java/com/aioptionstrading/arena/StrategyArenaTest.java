package com.aioptionstrading.arena;

import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.decision.EvidenceType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class StrategyArenaTest {

    private static final Instant NOW = Instant.parse("2026-12-12T00:00:00Z");
    private static final ArenaConfig SMALL = new ArenaConfig(List.of(ArenaPortfolio.values()),
            List.of(new Simulator.Scenario(5_000, CapitalMode.FIXED), new Simulator.Scenario(15_000, CapitalMode.REINVEST)),
            Assumptions.defaults(), 60, 20, 1, PromotionCriteria.defaults());

    @Test
    void runsSupportedContestantsAndNamesTheGaps() {
        HistoricalDataset data = SyntheticDataset.generate(42, List.of("AAA", "BBB", "CCC"), LocalDate.of(2025, 1, 6),
                140, 100);
        ArenaReport r = new StrategyArena().run(data, SMALL, NOW);

        assertThat(r.evidence()).isEqualTo(EvidenceType.BACKTEST);
        assertThat(r.labels()).anyMatch(l -> l.startsWith("Synthetic data"));
        assertThat(r.contestants()).extracting(ArenaReport.Contestant::portfolio, ArenaReport.Contestant::supported)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(ArenaPortfolio.A_TECHNICAL, true),
                        org.assertj.core.groups.Tuple.tuple(ArenaPortfolio.B_OPTION_OMEGA, false),
                        org.assertj.core.groups.Tuple.tuple(ArenaPortfolio.C_WHALES, true),
                        org.assertj.core.groups.Tuple.tuple(ArenaPortfolio.D_AI_ADAPTIVE, false),
                        org.assertj.core.groups.Tuple.tuple(ArenaPortfolio.E_COMBINED, true));
        assertThat(r.providerGaps()).hasSize(2);

        ArenaReport.ScenarioResult a = r.contestants().get(0).scenarios().get(0);
        assertThat(a.wholePeriod()).hasSize(EntryStyle.values().length * ExitStyle.values().length);
        assertThat(a.windows()).hasSize(4);
        for (ArenaReport.Window w : a.windows()) {
            assertThat(w.trainTo()).isBefore(w.testFrom());
        }
        assertThat(a.outOfSample()).isNotNull();
        LocalDate firstTest = a.windows().get(0).testFrom();
        assertThat(a.outOfSampleTrades()).allSatisfy(t -> assertThat(t.opened()).isAfter(firstTest));
        assertThat(a.promotion().criteriaVersion()).isEqualTo("promotion-v1");
    }

    @Test
    void theSameDatasetAndSettingsGiveTheSameReportAndKey() {
        HistoricalDataset data = SyntheticDataset.generate(9, List.of("AAA", "BBB"), LocalDate.of(2025, 1, 6), 100, 0);
        ArenaReport one = new StrategyArena().run(data, SMALL, NOW);
        ArenaReport two = new StrategyArena().run(SyntheticDataset.generate(9, List.of("AAA", "BBB"),
                LocalDate.of(2025, 1, 6), 100, 0), SMALL, NOW);
        assertThat(two).isEqualTo(one);
        assertThat(StrategyArena.runKey(SyntheticDataset.generate(10, List.of("AAA", "BBB"), LocalDate.of(2025, 1, 6),
                100, 0), SMALL)).isNotEqualTo(one.runKey());
    }

    @Test
    void withoutPublishedFlowReadsTheFlowContestantsAreNotRun() {
        HistoricalDataset withFlow = SyntheticDataset.generate(3, List.of("AAA"), LocalDate.of(2025, 1, 6), 90, 0);
        List<MarketDay> stripped = withFlow.days().stream().map(d -> new MarketDay(d.date(), d.universe(), d.bars(),
                d.instruments(), d.quotes(), List.of())).toList();
        HistoricalDataset noFlow = new HistoricalDataset("no-flow", "1", false, true, stripped);
        ArenaReport r = new StrategyArena().run(noFlow, SMALL, NOW);
        assertThat(r.contestants().stream().filter(ArenaReport.Contestant::supported).map(ArenaReport.Contestant::portfolio))
                .containsExactly(ArenaPortfolio.A_TECHNICAL);
        assertThat(r.labels()).anyMatch(l -> l.contains("survivorship"));
    }

    @Test
    void tooShortAHistoryIsNeverPromoted() {
        HistoricalDataset data = SyntheticDataset.generate(5, List.of("AAA"), LocalDate.of(2025, 1, 6), 50, 0);
        ArenaReport.ScenarioResult s = new StrategyArena().run(data, SMALL, NOW).contestants().get(0).scenarios().get(0);
        assertThat(s.outOfSample()).isNull();
        assertThat(s.promotion().promoteToPaper()).isFalse();
    }

    @Test
    void aDelistedTickerIsTradableOnlyWhileListed() {
        HistoricalDataset data = SyntheticDataset.generate(42, List.of("AAA", "GONE"), LocalDate.of(2025, 1, 6), 90, 40);
        LocalDate lastListed = data.days().get(39).date();
        assertThat(data.days().get(40).universe()).doesNotContain("GONE");
        ArenaReport r = new StrategyArena().run(data, SMALL, NOW);
        r.contestants().stream().filter(ArenaReport.Contestant::supported).flatMap(c -> c.scenarios().stream())
                .flatMap(s -> s.outOfSampleTrades().stream()).filter(t -> t.instrumentKey().startsWith("GONE"))
                .forEach(t -> assertThat(t.opened()).isBeforeOrEqualTo(lastListed.plusDays(3)));
    }

    @Test
    void outOfSampleScoringStopsAtTheLastTestWindowAndChargesOnlyItsCalendarDays() {
        // 90 days with 40 training and 20 test days: test windows end at day 79, ten days before the data.
        HistoricalDataset data = SyntheticDataset.generate(11, List.of("AAA", "BBB"), LocalDate.of(2025, 1, 6), 90, 0);
        ArenaConfig config = new ArenaConfig(List.of(ArenaPortfolio.A_TECHNICAL),
                List.of(new Simulator.Scenario(5_000, CapitalMode.FIXED)), Assumptions.defaults(), 40, 20, 1,
                PromotionCriteria.defaults());
        ArenaReport.ScenarioResult s = new StrategyArena().run(data, config, NOW).contestants().get(0).scenarios()
                .get(0);

        LocalDate firstTest = s.windows().get(0).testFrom();
        LocalDate lastTest = s.windows().get(s.windows().size() - 1).testTo();
        assertThat(lastTest).isBefore(data.days().get(data.days().size() - 1).date());
        assertThat(s.outOfSampleTrades()).allSatisfy(t -> assertThat(t.closed()).isBeforeOrEqualTo(lastTest));

        LocalDate beforeTest = data.days().get(data.days().indexOf(data.days().stream()
                .filter(d -> d.date().equals(firstTest)).findFirst().orElseThrow()) - 1).date();
        double expected = Assumptions.defaults().monthlyOperatingCost() * 12 / 365.0
                * java.time.temporal.ChronoUnit.DAYS.between(beforeTest, lastTest);
        assertThat(s.outOfSample().operatingCosts()).isCloseTo(expected, org.assertj.core.api.Assertions.within(0.01));
    }
}
