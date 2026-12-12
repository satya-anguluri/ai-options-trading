package com.aioptionstrading.paper;

import static com.aioptionstrading.paper.PaperHarness.CHRISTMAS;
import static com.aioptionstrading.paper.PaperHarness.MONDAY;
import static com.aioptionstrading.paper.PaperHarness.QQQ_CALL;
import static com.aioptionstrading.paper.PaperHarness.SPY_CALL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.aioptionstrading.broker.Broker;
import com.aioptionstrading.broker.BrokerCapabilities;
import com.aioptionstrading.broker.OrderSubmission;
import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.order.OrderStatus;
import com.aioptionstrading.risk.KillSwitchState;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The acceptance scenarios for autonomous paper trading, each run end to end through a simulated paper
 * broker: candidate, risk check, eligibility, order, fill, management and the performance record.
 */
class PaperTradingScenarioTest {

    private final PaperHarness h = new PaperHarness();

    @Test
    void noTradeWhenNothingQualifies() {
        TickReport empty = h.run();
        assertThat(empty.status()).isEqualTo(TickReport.Status.NO_TRADE);
        assertThat(empty.notes()).contains("No candidates met the strategy's rules");

        // A contract too expensive for one position is a no-trade, not an order.
        h.quote(SPY_CALL, "9.80", "10.00");
        h.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow"));
        TickReport tooBig = h.run();
        assertThat(tooBig.status()).isEqualTo(TickReport.Status.NO_TRADE);
        assertThat(tooBig.notes()).anyMatch(n -> n.contains("no trade"));
        assertThat(h.broker.openOrders()).isEmpty();
        assertThat(h.held(SPY_CALL)).isZero();
    }

    @Test
    void successfulTradeFromEntryToProfitableExit() {
        h.quote(SPY_CALL, "0.75", "0.80");
        h.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow"));

        TickReport entry = h.run();
        assertThat(entry.status()).isEqualTo(TickReport.Status.TRADED);
        assertThat(entry.actions()).containsExactly("Buy 6 " + SPY_CALL.compact() + " at 0.80");
        assertThat(h.held(SPY_CALL)).isEqualTo(6);

        h.clock.advance(Duration.ofMinutes(30));
        h.quote(SPY_CALL, "1.70", "1.75");
        TickReport exit = h.run();
        assertThat(exit.actions()).singleElement().asString().startsWith("Sell 6 " + SPY_CALL.compact() + " at 1.70");
        assertThat(h.held(SPY_CALL)).isZero();

        h.clock.advance(Duration.ofMinutes(30));
        assertThat(h.run().status()).isEqualTo(TickReport.Status.NO_TRADE);

        PerformanceLedger.Summary s = h.engine.ledger().summary();
        assertThat(s.closedTrades()).singleElement().satisfies(t -> {
            assertThat(t.pnl()).isEqualByComparingTo("532.20"); // 6 x (170 - 80) less 12 x 0.65
            assertThat(t.win()).isTrue();
        });
        assertThat(s.commissions()).isEqualByComparingTo("7.80");
        assertThat(s.equity()).isEqualByComparingTo("5532.20");
    }

    @Test
    void lossIsStoppedOutAndKeptInTheRecord() {
        h.quote(SPY_CALL, "0.75", "0.80");
        h.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow"));
        h.run();

        h.clock.advance(Duration.ofMinutes(30));
        h.quote(SPY_CALL, "0.35", "0.40");
        TickReport stop = h.run();
        assertThat(stop.actions()).singleElement().asString().contains("Down 56%");

        h.clock.advance(Duration.ofMinutes(30));
        h.run();
        PerformanceLedger.Summary s = h.engine.ledger().summary();
        assertThat(s.closedTrades()).singleElement().satisfies(t -> assertThat(t.pnl()).isEqualByComparingTo("-277.80"));
        assertThat(s.losses()).isEqualTo(1);
        assertThat(s.maxDrawdown()).isPositive();
    }

    @Test
    void stagedEntryBuildsThePositionOverSeveralOrders() {
        h.quote(SPY_CALL, "0.75", "0.80");
        h.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow").staged(3));

        for (int stage = 1; stage <= 3; stage++) {
            TickReport tick = h.run();
            assertThat(tick.actions()).singleElement().asString().contains("stage " + stage + " of 3");
            assertThat(h.held(SPY_CALL)).isEqualTo(2L * stage);
            h.clock.advance(Duration.ofMinutes(15));
        }
        TickReport done = h.run();
        assertThat(done.actions()).isEmpty();
        assertThat(h.held(SPY_CALL)).isEqualTo(6);
        assertThat(h.broker.orderByClientOrderId(h.engine.entryOrderId("spy-1", 3))).isPresent();
    }

    @Test
    void partialExitTakesHalfOnceThenLetsTheRestRun() {
        h.quote(SPY_CALL, "0.75", "0.80");
        h.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow"));
        h.run();

        h.clock.advance(Duration.ofMinutes(30));
        h.quote(SPY_CALL, "1.25", "1.30");
        TickReport half = h.run();
        assertThat(half.actions()).singleElement().asString().startsWith("Sell 3 ").contains("taking half");
        assertThat(h.held(SPY_CALL)).isEqualTo(3);

        h.clock.advance(Duration.ofMinutes(30));
        assertThat(h.run().actions()).isEmpty();
        assertThat(h.held(SPY_CALL)).isEqualTo(3);

        h.clock.advance(Duration.ofMinutes(30));
        h.quote(SPY_CALL, "1.70", "1.75");
        assertThat(h.run().actions()).singleElement().asString().startsWith("Sell 3 ");
        assertThat(h.held(SPY_CALL)).isZero();
        h.clock.advance(Duration.ofMinutes(30));
        h.run();
        assertThat(h.engine.ledger().summary().closedTrades()).singleElement()
                .satisfies(t -> assertThat(t.pnl()).isEqualByComparingTo("397.20")); // 3x45 + 3x90 less 7.80
    }

    @Test
    void outageSendsNothingAndTradingResumesAfterwards() {
        h.quote(SPY_CALL, "0.75", "0.80");
        h.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow"));
        h.broker.setOutage(true);

        TickReport down = h.run();
        assertThat(down.status()).isEqualTo(TickReport.Status.OUTAGE);
        assertThat(down.actions()).isEmpty();
        assertThat(h.research).hasSize(1);

        h.broker.setOutage(false);
        h.clock.advance(Duration.ofMinutes(5));
        assertThat(h.run().status()).isEqualTo(TickReport.Status.TRADED);
        assertThat(h.held(SPY_CALL)).isEqualTo(6);
    }

    @Test
    void lostOrderReplyIsLookedUpNotResent() {
        h.quote(SPY_CALL, "0.75", "0.80");
        h.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow"));
        h.broker.loseNextSubmitReply();

        TickReport tick = h.run();
        assertThat(tick.status()).isEqualTo(TickReport.Status.TRADED);
        assertThat(h.held(SPY_CALL)).isEqualTo(6);
        h.clock.advance(Duration.ofMinutes(5));
        h.run();
        assertThat(h.held(SPY_CALL)).isEqualTo(6);
        assertThat(h.engine.unknownOrders()).isEmpty();
    }

    @Test
    void riskRejectionStopsTheOrder() {
        h.quote(SPY_CALL, "0.75", "0.80");
        h.ideas.add(new Candidate("spy-thin", "SPY", null, null, SPY_CALL, 1, null, null, false, "thin market"));

        TickReport tick = h.run();
        assertThat(tick.status()).isEqualTo(TickReport.Status.NO_TRADE);
        assertThat(tick.notes()).anyMatch(n -> n.contains("risk check rejected it") && n.contains("liquidity"));
        assertThat(tick.riskRejections()).containsExactly("Fails liquidity checks");
        assertThat(h.broker.orderByClientOrderId(h.engine.entryOrderId("spy-thin", 1))).isEmpty();
    }

    @Test
    void partialFillsAreTrackedUntilTheOrderCompletes() {
        PaperHarness thin = new PaperHarness(h.portfolio, new FillModel(new BigDecimal("0.65"), 2));
        thin.quote(SPY_CALL, "0.75", "0.80");
        thin.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow"));

        thin.run();
        assertThat(thin.broker.orderByClientOrderId(thin.engine.entryOrderId("spy-1", 1))).get()
                .satisfies(o -> assertThat(o.status()).isEqualTo(OrderStatus.PARTIALLY_FILLED));
        assertThat(thin.held(SPY_CALL)).isEqualTo(2);

        thin.clock.advance(Duration.ofMinutes(5));
        TickReport working = thin.run();
        assertThat(working.notes()).contains("spy-1: stage 1 of 1 is still working");
        assertThat(working.status()).isEqualTo(TickReport.Status.NO_TRADE);
        assertThat(thin.held(SPY_CALL)).isEqualTo(4);

        thin.clock.advance(Duration.ofMinutes(5));
        thin.run();
        thin.clock.advance(Duration.ofMinutes(5));
        TickReport after = thin.run();
        assertThat(thin.held(SPY_CALL)).isEqualTo(6);
        assertThat(after.notes()).noneMatch(n -> n.contains("ledger shows"));
        assertThat(thin.engine.ledger().entries()).filteredOn(e -> e.kind() == LedgerEntry.Kind.BUY).hasSize(3);
    }

    @Test
    void killSwitchAllowsExitsOnly() {
        h.quote(SPY_CALL, "0.75", "0.80");
        h.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow"));
        h.run();

        h.killSwitch.set(KillSwitchState.HALTED);
        h.clock.advance(Duration.ofMinutes(30));
        h.quote(SPY_CALL, "0.35", "0.40");
        h.quote(QQQ_CALL, "0.75", "0.80");
        h.ideas.add(Candidate.single("qqq-1", QQQ_CALL, "flow"));
        TickReport halted = h.run();
        assertThat(halted.status()).isEqualTo(TickReport.Status.HALTED);
        assertThat(halted.actions()).singleElement().asString().startsWith("Sell 6 " + SPY_CALL.compact());
        assertThat(h.held(QQQ_CALL)).isZero();
    }

    @Test
    void recoveryAfterAHaltTradesAtReducedSize() {
        h.killSwitch.set(KillSwitchState.RECOVERY);
        h.quote(SPY_CALL, "0.75", "0.80");
        h.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow"));
        TickReport tick = h.run();
        assertThat(tick.actions()).singleElement().asString().contains("Buy 3 ").contains("resized from 6");
    }

    @Test
    void outsideTheSessionOnlyResearchRuns() {
        h.quote(SPY_CALL, "0.75", "0.80");
        h.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow"));

        h.moveTo(MONDAY.minusDays(2), 10, 0); // Saturday
        assertThat(h.run().status()).isEqualTo(TickReport.Status.RESEARCH_ONLY);
        h.moveTo(MONDAY, 8, 0); // before the open
        assertThat(h.run().status()).isEqualTo(TickReport.Status.RESEARCH_ONLY);
        h.moveTo(CHRISTMAS, 11, 0); // holiday
        assertThat(h.run().status()).isEqualTo(TickReport.Status.RESEARCH_ONLY);

        assertThat(h.research).hasSize(3);
        assertThat(h.broker.openOrders()).isEmpty();
        assertThat(h.held(SPY_CALL)).isZero();
    }

    @Test
    void anUnexplainedPositionBlocksEntriesUntilAdopted() {
        h.broker.putPosition(QQQ_CALL, 2, new BigDecimal("1.00"));
        h.quote(SPY_CALL, "0.75", "0.80");
        h.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow"));

        TickReport blocked = h.run();
        assertThat(blocked.status()).isEqualTo(TickReport.Status.BLOCKED);
        assertThat(blocked.notes()).anyMatch(n -> n.contains("holds 2 " + QQQ_CALL.compact()));
        assertThat(h.held(SPY_CALL)).isZero();

        h.engine.adopt(QQQ_CALL.compact(), "operator");
        h.clock.advance(Duration.ofMinutes(5));
        assertThat(h.run().status()).isEqualTo(TickReport.Status.TRADED);
    }

    @Test
    void restartRecoversFromTheLedgerWithoutResending() {
        h.quote(SPY_CALL, "0.75", "0.80");
        h.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow"));
        h.run();

        h.engine = h.newEngine(); // the process restarted; broker and ledger store remain
        h.clock.advance(Duration.ofMinutes(5));
        TickReport again = h.run();
        assertThat(again.status()).isEqualTo(TickReport.Status.NO_TRADE);
        assertThat(h.held(SPY_CALL)).isEqualTo(6);

        h.quote(SPY_CALL, "0.35", "0.40");
        h.clock.advance(Duration.ofMinutes(5));
        assertThat(h.run().actions()).singleElement().asString().startsWith("Sell 6");
        h.engine = h.newEngine();
        h.clock.advance(Duration.ofMinutes(5));
        h.run();
        assertThat(h.engine.ledger().entries()).filteredOn(e -> e.kind() == LedgerEntry.Kind.BUY).hasSize(1);
        assertThat(h.engine.ledger().entries()).filteredOn(e -> e.kind() == LedgerEntry.Kind.SELL).hasSize(1);
        assertThat(h.engine.ledger().summary().closedTrades()).hasSize(1);
    }

    @Test
    void expiredContractsAreSettledIntoTheRecord() {
        OccSymbol weekly = new OccSymbol("SPY", LocalDate.of(2026, 12, 18), OptionRight.CALL, new BigDecimal("600"));
        h.quote(weekly, "0.75", "0.80");
        h.quotes.underlying("SPY", "590");
        h.ideas.add(Candidate.single("spy-w", weekly, "flow"));
        h.run();
        assertThat(h.held(weekly)).isEqualTo(6);

        h.quotes.remove(weekly); // no market to sell into before expiration
        h.moveTo(LocalDate.of(2026, 12, 17), 10, 0);
        assertThat(h.run().notes()).anyMatch(n -> n.contains("no bid to sell at"));

        h.moveTo(LocalDate.of(2026, 12, 18), 16, 30);
        TickReport after = h.run();
        assertThat(after.status()).isEqualTo(TickReport.Status.RESEARCH_ONLY);
        assertThat(after.notes()).noneMatch(n -> n.contains("ledger shows"));
        assertThat(h.held(weekly)).isZero();
        assertThat(h.engine.ledger().summary().closedTrades()).singleElement()
                .satisfies(t -> assertThat(t.pnl()).isEqualByComparingTo("-483.90"));
    }

    @Test
    void fiveAndFifteenThousandPortfoliosRunIndependently() {
        PaperHarness large = new PaperHarness(
                PaperPortfolioConfig.large().withRiskPerPosition(new BigDecimal("0.10")), FillModel.defaults());
        for (PaperHarness p : List.of(h, large)) {
            p.quote(SPY_CALL, "0.75", "0.80");
            p.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow"));
        }
        PaperTradingJob job = new PaperTradingJob(List.of(new PaperTradingJob.Runner(h.engine, h.broker),
                new PaperTradingJob.Runner(large.engine, large.broker)));

        List<TickReport> reports = job.runOnce();
        assertThat(reports).extracting(TickReport::portfolio).containsExactly("p5k", "p15k");
        assertThat(h.held(SPY_CALL)).isEqualTo(6);
        assertThat(large.held(SPY_CALL)).isEqualTo(18);
        assertThat(h.broker.account().cash()).isEqualByComparingTo("4516.10");
        assertThat(large.broker.account().cash()).isEqualByComparingTo("13548.30");
    }

    @Test
    void reinvestmentSizesOnEquityAndSetAsideSizesOnStartingCash() {
        PaperHarness compounding = new PaperHarness(h.portfolio.withReinvest(true), FillModel.defaults());
        PaperHarness setAside = new PaperHarness(h.portfolio.withReinvest(false), FillModel.defaults());
        for (PaperHarness p : List.of(compounding, setAside)) {
            p.quote(SPY_CALL, "0.75", "0.80");
            p.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow"));
            p.run();
            p.clock.advance(Duration.ofMinutes(30));
            p.quote(SPY_CALL, "1.70", "1.75");
            p.run();
            p.clock.advance(Duration.ofMinutes(30));
            p.quote(QQQ_CALL, "0.45", "0.50");
            p.ideas.add(Candidate.single("qqq-1", QQQ_CALL, "flow"));
            p.run();
        }
        assertThat(compounding.held(QQQ_CALL)).isEqualTo(10); // 10% of 5,532.20 at 50.65 each
        assertThat(setAside.held(QQQ_CALL)).isEqualTo(9); // 10% of 5,000 at 50.65 each
    }

    @Test
    void operatingCostsAreChargedEveryDayAgainstTheResult() {
        PaperHarness costly = new PaperHarness(h.portfolio, FillModel.defaults());
        costly.run();
        costly.moveTo(MONDAY.plusDays(3), 10, 0); // Thursday; Tuesday and Wednesday are caught up
        costly.run();
        costly.run();

        PerformanceLedger.Summary s = costly.engine.ledger().summary();
        assertThat(costly.engine.ledger().entries())
                .filteredOn(e -> e.kind() == LedgerEntry.Kind.OPERATING_COST).hasSize(4);
        assertThat(s.operatingCosts()).isEqualByComparingTo("16.4384"); // 4 x 125 x 12 / 365
        assertThat(s.netAfterCosts()).isEqualByComparingTo("-16.4384");
    }

    @Test
    void promotionReportJudgesTheRecordAndDisclosesFillAssumptions() {
        h.quote(SPY_CALL, "0.75", "0.80");
        h.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow"));
        h.run();
        h.clock.advance(Duration.ofMinutes(30));
        h.quote(SPY_CALL, "1.70", "1.75");
        h.run();
        h.clock.advance(Duration.ofMinutes(30));
        h.run();

        PromotionReport strict = PaperValidation.report(h.portfolio, h.engine.ledger(), ValidationPolicy.defaults(),
                FillModel.defaults());
        assertThat(strict.readyForReview()).isFalse();
        assertThat(strict.reasons()).anyMatch(r -> r.contains("needs 40")).anyMatch(r -> r.contains("needs 20"));
        assertThat(strict.fillAssumptions()).anyMatch(a -> a.contains("ask"));

        PromotionReport lenient = PaperValidation.report(h.portfolio, h.engine.ledger(),
                new ValidationPolicy("test", 1, 1, new BigDecimal("0.20"), true), FillModel.defaults());
        assertThat(lenient.readyForReview()).isTrue();
        assertThat(lenient.netAfterCosts()).isPositive();
        assertThat(lenient.reasons()).singleElement().asString().contains("live trading still needs");
    }

    @Test
    void refusesABrokerThatIsNotPaper() {
        Broker live = mock(Broker.class);
        when(live.capabilities()).thenReturn(new BrokerCapabilities("live", false, 4, false, true, 200, List.of()));
        assertThatThrownBy(() -> new PaperTradingEngine(h.portfolio, live, h.quotes, (p, n) -> List.of(),
                RuleExitAdvisor.defaults(), (p, s) -> null, () -> KillSwitchState.ACTIVE,
                new OrderSubmission(live, 1, Duration.ZERO, d -> { }),
                new PerformanceLedger("p5k", BigDecimal.TEN, new InMemoryLedgerStore()), BigDecimal.ZERO,
                Clock.systemUTC()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("paper broker");
    }
}
