package com.aioptionstrading.arena;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.aioptionstrading.market.OptionRight;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import org.junit.jupiter.api.Test;

class SimulatorTest {

    static final LocalDate D0 = LocalDate.of(2026, 1, 5);
    static final Instrument CALL = new Instrument("XYZ C100", "XYZ", OptionRight.CALL, D0.plusDays(60), 100, 100);

    /** One day per entry of {@code asks}; the bid is the ask minus 0.10; null means no quote. */
    static List<MarketDay> days(double underlying, Double... asks) {
        List<MarketDay> out = new ArrayList<>();
        for (int i = 0; i < asks.length; i++) {
            LocalDate d = D0.plusDays(i);
            Map<String, Quote> q = asks[i] == null ? Map.of()
                    : Map.of(CALL.key(), new Quote(CALL.key(), asks[i] - 0.10, asks[i]));
            out.add(new MarketDay(d, Set.of("XYZ"), Map.of("XYZ", new Bar(d, underlying, underlying, underlying,
                    underlying)), List.of(CALL), q, List.of()));
        }
        return out;
    }

    /** Wants the call every day on the listed day indexes. */
    static ArenaStrategy wants(int[] onDays, BiPredicate<PointInTimeView, String> invalid) {
        return new ArenaStrategy() {
            @Override
            public List<Proposal> propose(PointInTimeView view) {
                int idx = (int) java.time.temporal.ChronoUnit.DAYS.between(D0, view.date());
                for (int d : onDays) {
                    if (d == idx) {
                        return List.of(new Proposal(CALL.key(), 0.5, "test"));
                    }
                }
                return List.of();
            }

            @Override
            public boolean thesisInvalid(PointInTimeView view, String key) {
                return invalid.test(view, key);
            }
        };
    }

    static Assumptions noCosts() {
        return new Assumptions(0, 0, 0, 0.10, 3, 0.5, 0.5, 0.25, 0.2, 30, 5);
    }

    static final Simulator.Combo SINGLE_FIXED = new Simulator.Combo(EntryStyle.SINGLE, ExitStyle.FIXED);

    @Test
    void decidesAfterTheCloseAndFillsAtTheNextDaysAskWithCosts() {
        Assumptions a = new Assumptions(0.65, 0.01, 0, 0.10, 3, 0.5, 0.5, 0.25, 0.2, 30, 5);
        Simulator.Result r = new Simulator(a).run(days(100, 1.00, 2.00, 2.00, 2.00), wants(new int[] {0}, (v, k) -> false),
                new Simulator.Scenario(10_000, CapitalMode.FIXED), d -> SINGLE_FIXED);
        // Day 0 decision sizes on day 0's ask (1000 / 100 = 10 contracts), fills on day 1 at 2.00 * 1.01.
        Trade t = r.trades().get(0);
        assertThat(t.opened()).isEqualTo(D0.plusDays(1));
        assertThat(t.contracts()).isEqualTo(10);
        assertThat(t.averageCost()).isCloseTo(2.02 + 0.0065, within(0.01));
        assertThat(t.exitReason()).isEqualTo("end of data");
        assertThat(r.fees()).isCloseTo(0.65 * 20, within(0.001));
    }

    @Test
    void takesProfitAtTheTargetAndStopsOutAtTheStop() {
        Simulator sim = new Simulator(noCosts());
        Simulator.Result win = sim.run(days(100, 1.0, 1.0, 1.6, 1.6, 1.6), wants(new int[] {0}, (v, k) -> false),
                new Simulator.Scenario(10_000, CapitalMode.FIXED), d -> SINGLE_FIXED);
        assertThat(win.trades().get(0).exitReason()).isEqualTo("target");
        assertThat(win.trades().get(0).netPnl()).isCloseTo(10 * 100 * (1.5 - 1.0), within(0.01));

        Simulator.Result loss = sim.run(days(100, 1.0, 1.0, 0.45, 0.45, 0.45), wants(new int[] {0}, (v, k) -> false),
                new Simulator.Scenario(10_000, CapitalMode.FIXED), d -> SINGLE_FIXED);
        assertThat(loss.trades().get(0).exitReason()).isEqualTo("stop");
        assertThat(loss.trades().get(0).netPnl()).isNegative();
    }

    @Test
    void anOrderWithNoQuoteTheNextDayIsDroppedAndCounted() {
        Simulator.Result r = new Simulator(noCosts()).run(days(100, 1.0, null, 1.0), wants(new int[] {0}, (v, k) -> false),
                new Simulator.Scenario(10_000, CapitalMode.FIXED), d -> SINGLE_FIXED);
        assertThat(r.trades()).isEmpty();
        assertThat(r.unfilled()).isEqualTo(1);
    }

    @Test
    void expiredOptionsSettleAtIntrinsicValue() {
        Instrument shortDated = new Instrument("XYZ C90", "XYZ", OptionRight.CALL, D0.plusDays(2), 90, 100);
        List<MarketDay> days = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            LocalDate d = D0.plusDays(i);
            Map<String, Quote> q = i < 2 ? Map.of(shortDated.key(), new Quote(shortDated.key(), 9.9, 10.0)) : Map.of();
            days.add(new MarketDay(d, Set.of("XYZ"), Map.of("XYZ", new Bar(d, 104, 104, 104, 104)), List.of(shortDated),
                    q, List.of()));
        }
        ArenaStrategy s = new ArenaStrategy() {
            @Override
            public List<Proposal> propose(PointInTimeView v) {
                return v.date().equals(D0) ? List.of(new Proposal(shortDated.key(), 1, "t")) : List.of();
            }

            @Override
            public boolean thesisInvalid(PointInTimeView v, String k) {
                return false;
            }
        };
        Assumptions a = new Assumptions(0, 0, 0, 0.10, 3, 5, 0.9, 0.25, 0.2, 30, 0);
        Simulator.Result r = new Simulator(a).run(days, s, new Simulator.Scenario(10_000, CapitalMode.FIXED),
                d -> SINGLE_FIXED);
        assertThat(r.trades().get(0).exitReason()).isEqualTo("expiry");
        assertThat(r.trades().get(0).exitPrice()).isEqualTo(14.0);
    }

    @Test
    void stagedEntriesBuyAThirdADayWhileTheIdeaStands() {
        Simulator.Result r = new Simulator(noCosts()).run(days(100, 1.0, 1.0, 1.0, 1.0, 1.0),
                wants(new int[] {0, 1, 2}, (v, k) -> false), new Simulator.Scenario(9_000, CapitalMode.FIXED),
                d -> new Simulator.Combo(EntryStyle.STAGED, ExitStyle.FIXED));
        // Full size 9 contracts: 3 filled on each of days 1, 2 and 3, opened on the first fill's day.
        assertThat(r.trades()).singleElement().satisfies(t -> {
            assertThat(t.contracts()).isEqualTo(9);
            assertThat(t.opened()).isEqualTo(D0.plusDays(1));
        });
    }

    @Test
    void adaptiveExitsLeaveWhenTheIdeaIsInvalidated() {
        Simulator.Result r = new Simulator(noCosts()).run(days(100, 1.0, 1.0, 1.0, 1.0, 1.0),
                wants(new int[] {0}, (v, k) -> v.date().equals(D0.plusDays(2))), new Simulator.Scenario(10_000,
                        CapitalMode.FIXED), d -> new Simulator.Combo(EntryStyle.SINGLE, ExitStyle.ADAPTIVE));
        assertThat(r.trades().get(0).exitReason()).isEqualTo("invalidated");
        assertThat(r.trades().get(0).closed()).isEqualTo(D0.plusDays(3));
    }

    @Test
    void operatingCostsAreChargedEveryCalendarDay() {
        Assumptions a = new Assumptions(0, 0, 365, 0.10, 3, 0.5, 0.5, 0.25, 0.2, 30, 5);
        Simulator.Result r = new Simulator(a).run(days(100, 1.0, 1.0, 1.0), wants(new int[] {}, (v, k) -> false),
                new Simulator.Scenario(10_000, CapitalMode.FIXED), d -> SINGLE_FIXED);
        assertThat(r.operatingCosts()).isCloseTo(36, within(0.001));
        assertThat(r.equity().get(2)).isCloseTo(10_000 - 36, within(0.001));
    }

    @Test
    void sameInputsGiveTheSameResult() {
        HistoricalDataset data = SyntheticDataset.generate(7, List.of("AAA", "BBB"), D0, 80, 0);
        Simulator sim = new Simulator(Assumptions.defaults());
        Simulator.Result one = sim.run(data.days(), new com.aioptionstrading.arena.contestants.TechnicalRules(),
                new Simulator.Scenario(5_000, CapitalMode.REINVEST), d -> SINGLE_FIXED);
        Simulator.Result two = sim.run(data.days(), new com.aioptionstrading.arena.contestants.TechnicalRules(),
                new Simulator.Scenario(5_000, CapitalMode.REINVEST), d -> SINGLE_FIXED);
        assertThat(two).isEqualTo(one);
        assertThat(one.trades()).isNotEmpty();
    }

    static List<MarketDay> days(Instrument inst, double[] closes, Double... asks) {
        List<MarketDay> out = new ArrayList<>();
        for (int i = 0; i < asks.length; i++) {
            LocalDate d = D0.plusDays(i);
            Map<String, Quote> q = asks[i] == null ? Map.of()
                    : Map.of(inst.key(), new Quote(inst.key(), asks[i] - 0.10, asks[i]));
            out.add(new MarketDay(d, Set.of("XYZ"), Map.of("XYZ", new Bar(d, closes[i], closes[i], closes[i],
                    closes[i])), List.of(inst), q, List.of()));
        }
        return out;
    }

    static ArenaStrategy wantsOnce(Instrument inst) {
        return new ArenaStrategy() {
            @Override
            public List<Proposal> propose(PointInTimeView v) {
                return v.date().equals(D0) ? List.of(new Proposal(inst.key(), 1, "t")) : List.of();
            }

            @Override
            public boolean thesisInvalid(PointInTimeView v, String k) {
                return false;
            }
        };
    }

    @Test
    void whatIsLeftOnTheExpiryDateSettlesOnThatDaysCloseEvenWhenQuoted() {
        Instrument weekly = new Instrument("XYZ C100", "XYZ", OptionRight.CALL, D0.plusDays(2), 100, 100);
        // Quoted on its expiry day, when the underlying closes at 104; it falls to 96 the next day.
        List<MarketDay> days = days(weekly, new double[] {100, 100, 104, 96}, 1.0, 1.0, 4.0, null);
        Assumptions a = new Assumptions(0, 0, 0, 0.10, 3, 5, 0.9, 0.25, 0.2, 30, 0);
        Simulator.Result r = new Simulator(a).run(days, wantsOnce(weekly),
                new Simulator.Scenario(10_000, CapitalMode.FIXED), d -> SINGLE_FIXED);
        assertThat(r.trades()).singleElement().satisfies(t -> {
            assertThat(t.exitReason()).isEqualTo("expiry");
            assertThat(t.exitPrice()).isEqualTo(4.0);
            assertThat(t.closed()).isEqualTo(D0.plusDays(2));
        });
    }

    @Test
    void anUnquotedPositionAtTheEndIsWrittenOffNotSoldAtItsLastMark() {
        Simulator.Result r = new Simulator(noCosts()).run(days(100, 1.0, 2.0, null),
                wants(new int[] {0}, (v, k) -> false), new Simulator.Scenario(10_000, CapitalMode.FIXED),
                d -> SINGLE_FIXED);
        assertThat(r.writtenOff()).isEqualTo(1);
        assertThat(r.trades()).singleElement().satisfies(t -> {
            assertThat(t.exitPrice()).isZero();
            assertThat(t.exitReason()).startsWith("written off");
        });
        assertThat(r.equity().get(r.equity().size() - 1)).isCloseTo(10_000 - 10 * 100 * 2.0, within(0.01));

        Metrics m = Metrics.of(r, 10_000);
        assertThat(m.writtenOff()).isEqualTo(1);
        assertThat(PromotionCriteria.defaults().judge(m).reasons()).anyMatch(x -> x.contains("written off"));
    }

    @Test
    void aSaleBeforeExpiryPaysCommissionLikeAnyOtherSale() {
        Instrument nearExpiry = new Instrument("XYZ C100", "XYZ", OptionRight.CALL, D0.plusDays(6), 100, 100);
        Assumptions a = new Assumptions(0.65, 0, 0, 0.10, 3, 5, 0.9, 0.25, 0.2, 30, 5);
        Simulator.Result r = new Simulator(a).run(days(nearExpiry, new double[] {100, 100, 100, 100}, 1.0, 1.0, 1.0,
                1.0), wantsOnce(nearExpiry), new Simulator.Scenario(10_000, CapitalMode.FIXED), d -> SINGLE_FIXED);
        Trade t = r.trades().get(0);
        assertThat(t.exitReason()).isEqualTo("expiry exit");
        assertThat(t.closed()).isEqualTo(D0.plusDays(2));
        assertThat(r.fees()).isCloseTo(0.65 * 2 * t.contracts(), within(0.001));
    }

    @Test
    void aSaleAtTheEndOfTheDataCountsTowardTurnover() {
        Simulator.Result r = new Simulator(noCosts()).run(days(100, 1.0, 1.0, 1.0),
                wants(new int[] {0}, (v, k) -> false), new Simulator.Scenario(10_000, CapitalMode.FIXED),
                d -> SINGLE_FIXED);
        // 10 contracts bought at 1.00 and sold at the 0.90 bid.
        assertThat(r.tradedPremium()).isCloseTo(10 * 100 * (1.0 + 0.9), within(0.01));
    }

    @Test
    void aPartialSaleThatDoesNotFillIsTriedAgain() {
        Simulator.Result r = new Simulator(noCosts()).run(days(100, 1.0, 1.0, 1.6, null, 1.6, 1.6),
                wants(new int[] {0}, (v, k) -> false), new Simulator.Scenario(10_000, CapitalMode.FIXED),
                d -> new Simulator.Combo(EntryStyle.SINGLE, ExitStyle.PARTIAL));
        assertThat(r.unfilled()).isEqualTo(1);
        assertThat(r.trades()).anySatisfy(t -> {
            assertThat(t.exitReason()).isEqualTo("partial");
            assertThat(t.contracts()).isEqualTo(5);
        });
    }

    @Test
    void daysBeforeFundingPayNoOperatingCosts() {
        Assumptions a = new Assumptions(0, 0, 365, 0.10, 3, 0.5, 0.5, 0.25, 0.2, 30, 5);
        Simulator.Result r = new Simulator(a).run(days(100, 1.0, 1.0, 1.0), wants(new int[] {}, (v, k) -> false),
                new Simulator.Scenario(10_000, CapitalMode.FIXED), d -> null, D0.plusDays(2));
        assertThat(r.operatingCosts()).isCloseTo(12, within(0.001));
        assertThat(r.equity().get(1)).isEqualTo(10_000.0);
    }
}
