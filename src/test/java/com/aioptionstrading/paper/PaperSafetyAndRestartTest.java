package com.aioptionstrading.paper;

import static com.aioptionstrading.paper.PaperHarness.MONDAY;
import static com.aioptionstrading.paper.PaperHarness.QQQ_CALL;
import static com.aioptionstrading.paper.PaperHarness.SPY_CALL;
import static com.aioptionstrading.paper.PaperHarness.at;
import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.order.OrderStatus;
import com.aioptionstrading.risk.Exposure;
import com.aioptionstrading.risk.KillSwitchState;
import com.aioptionstrading.risk.RiskState;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/** What the engine must not lose to a halt, an exit or a restart. */
class PaperSafetyAndRestartTest {

    private final PaperHarness h = new PaperHarness();

    private PaperHarness thin() {
        return new PaperHarness(h.portfolio, new FillModel(new BigDecimal("0.65"), 2));
    }

    @Test
    void theFirstTickNeverAsksForSettlementsWithoutAStartingPoint() {
        PaperHarness strict = new PaperHarness(h.portfolio, FillModel.defaults(), new InMemoryLedgerStore(), true);
        strict.quote(SPY_CALL, "0.75", "0.80");
        strict.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow"));
        assertThat(strict.run().status()).isEqualTo(TickReport.Status.TRADED);

        strict.engine = strict.newEngine(); // restart: the cursor comes from the record
        strict.clock.advance(Duration.ofMinutes(5));
        assertThat(strict.run().status()).isEqualTo(TickReport.Status.NO_TRADE);
    }

    @Test
    void aHaltCancelsRestingEntriesBeforeTheyCanFill() {
        PaperHarness thin = thin();
        thin.quote(SPY_CALL, "0.75", "0.80");
        thin.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow"));
        thin.run();
        assertThat(thin.held(SPY_CALL)).isEqualTo(2);

        thin.killSwitch.set(KillSwitchState.HALTED);
        thin.clock.advance(Duration.ofMinutes(5));
        PaperTradingJob job = new PaperTradingJob(List.of(new PaperTradingJob.Runner(thin.engine, thin.broker)));
        TickReport halted = job.runOnce().get(0);

        assertThat(halted.status()).isEqualTo(TickReport.Status.HALTED);
        assertThat(thin.held(SPY_CALL)).isEqualTo(2);
        assertThat(thin.broker.orderByClientOrderId(thin.engine.entryOrderId("spy-1", 1))).get()
                .satisfies(o -> assertThat(o.status()).isEqualTo(OrderStatus.CANCELED));
    }

    @Test
    void anExitCancelsTheRestingBuyAndDoesNotBuyAgainInTheSameTick() {
        PaperHarness thin = thin();
        thin.quote(SPY_CALL, "0.75", "0.80");
        thin.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow"));
        thin.run();
        assertThat(thin.held(SPY_CALL)).isEqualTo(2);

        thin.clock.advance(Duration.ofMinutes(30));
        thin.quote(SPY_CALL, "0.35", "0.40");
        TickReport stop = thin.engine.tick(); // the stop runs before the resting buy is matched again
        assertThat(stop.actions()).singleElement().asString().startsWith("Sell 2");
        assertThat(thin.broker.orderByClientOrderId(thin.engine.entryOrderId("spy-1", 1))).get()
                .satisfies(o -> assertThat(o.status()).isEqualTo(OrderStatus.CANCELED));

        thin.clock.advance(Duration.ofMinutes(5));
        thin.run();
        assertThat(thin.held(SPY_CALL)).isZero();
    }

    @Test
    void aStagedPositionThatIsExitedIsNotBuiltUpAgainInTheSameTick() {
        h.quote(SPY_CALL, "0.75", "0.80");
        h.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow").staged(3));
        h.run();
        assertThat(h.held(SPY_CALL)).isEqualTo(2);

        h.clock.advance(Duration.ofMinutes(30));
        h.quote(SPY_CALL, "0.35", "0.40");
        TickReport stop = h.run();
        assertThat(stop.actions()).singleElement().asString().startsWith("Sell 2");
        assertThat(h.broker.orderByClientOrderId(h.engine.entryOrderId("spy-1", 2))).isEmpty();
    }

    @Test
    void anOrderStillUnknownAfterARestartBlocksEntriesUntilConfirmedAbsent() {
        String ghost = "pp-p5k-x-ghost";
        h.engine.ledger().recordOrder(ghost, SPY_CALL.compact(), 1, h.clock.instant(), "reply lost before a restart");
        h.engine = h.newEngine();
        h.quote(SPY_CALL, "0.75", "0.80");
        h.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow"));

        TickReport blocked = h.run();
        assertThat(blocked.status()).isEqualTo(TickReport.Status.BLOCKED);
        assertThat(blocked.notes()).anyMatch(n -> n.contains(ghost) && n.contains("unknown outcome"));
        assertThat(h.held(SPY_CALL)).isZero();

        h.engine.confirmAbsent(ghost, "operator");
        h.engine = h.newEngine(); // the decision is in the record, so it survives a restart too
        h.clock.advance(Duration.ofMinutes(5));
        assertThat(h.run().status()).isEqualTo(TickReport.Status.TRADED);
    }

    @Test
    void theUnfilledRestOfAWorkingBuyCountsTowardExposure() {
        PaperHarness thin = thin();
        thin.quote(SPY_CALL, "0.75", "0.80");
        thin.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow"));
        thin.run();
        assertThat(thin.held(SPY_CALL)).isEqualTo(2);

        thin.clock.advance(Duration.ofMinutes(5));
        thin.quote(SPY_CALL, "0.80", "0.85"); // the rest of the buy no longer fills
        thin.quote(QQQ_CALL, "0.75", "0.80");
        thin.ideas.add(Candidate.single("qqq-1", QQQ_CALL, "flow"));
        thin.run();

        RiskState state = thin.riskStates.get(thin.riskStates.size() - 1);
        List<Exposure> spy = state.exposures().stream()
                .filter(e -> SPY_CALL.compact().equals(e.positionId())).toList();
        assertThat(spy).hasSize(2);
        assertThat(spy.stream().map(Exposure::maxLoss).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("482.60"); // 2 held at their 160.00 cost + 4 working at 80.65 with commission
        assertThat(state.pendingOrderCash()).isEqualByComparingTo("0");
    }

    @Test
    void aRestartKeepsTheEquityPeakAndTheDaysStartingEquity() {
        h.engine.ledger().recordEquity(at(MONDAY.minusDays(3), 10, 0), new BigDecimal("7000"));
        h.engine.ledger().recordEquity(at(MONDAY, 9, 45), new BigDecimal("5200"));
        h.engine = h.newEngine();
        h.quote(SPY_CALL, "0.75", "0.80");
        h.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow"));
        h.run();

        RiskState state = h.riskStates.get(h.riskStates.size() - 1);
        assertThat(state.peakEquity()).isEqualByComparingTo("7000");
        assertThat(state.pnlToday()).isEqualByComparingTo("-200");
    }

    @Test
    void riskDetailsOfHeldContractsSurviveARestart() {
        h.quote(SPY_CALL, "0.75", "0.80");
        h.ideas.add(new Candidate("spy-1", "SPY", "ETF", "broad", SPY_CALL, 1, new BigDecimal("0.50"),
                new BigDecimal("0.10"), true, "flow"));
        h.run();

        h.engine = h.newEngine();
        h.ideas.clear();
        h.quote(QQQ_CALL, "0.75", "0.80");
        h.ideas.add(Candidate.single("qqq-1", QQQ_CALL, "flow"));
        h.clock.advance(Duration.ofMinutes(5));
        h.run();

        RiskState state = h.riskStates.get(h.riskStates.size() - 1);
        assertThat(state.exposures()).filteredOn(e -> SPY_CALL.compact().equals(e.positionId())).singleElement()
                .satisfies(e -> {
                    assertThat(e.sector()).isEqualTo("ETF");
                    assertThat(e.correlationGroup()).isEqualTo("broad");
                    assertThat(e.delta()).isEqualByComparingTo("300"); // 0.50 x 6 x 100
                });
    }

    @Test
    void twoIdeasForOneContractInOneTickBuildOnePosition() {
        h.quote(SPY_CALL, "0.75", "0.80");
        h.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow"));
        h.ideas.add(Candidate.single("spy-2", SPY_CALL, "flow again"));

        TickReport tick = h.run();
        assertThat(tick.actions()).hasSize(1);
        assertThat(h.held(SPY_CALL)).isEqualTo(6);
    }

    @Test
    void orderIdsStayDistinctForIdeasThatShareABeginningOrDifferOnlyInSymbols() {
        String a = h.engine.entryOrderId("20261214-SPY-C600-flow-strong-a", 1);
        String b = h.engine.entryOrderId("20261214-SPY-C600-flow-strong-b", 1);
        assertThat(a).isNotEqualTo(b).startsWith("pp-p5k-e-");
        assertThat(h.engine.entryOrderId("a/b", 1)).isNotEqualTo(h.engine.entryOrderId("a_b", 1));
        assertThat(h.engine.entryOrderId("20261214-SPY-C600-flow-strong-a", 1)).isEqualTo(a);
        assertThat(a.length()).isLessThanOrEqualTo(64);
    }

    @Test
    void aRestartedSimulatedBrokerAgreesWithTheRecord() {
        h.quote(SPY_CALL, "0.75", "0.80");
        h.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow"));
        h.run();
        h.clock.advance(Duration.ofMinutes(1));
        h.run(); // collects the fill into the record
        BigDecimal cash = h.broker.account().cash();

        PaperHarness restarted = new PaperHarness(h.portfolio, FillModel.defaults(), h.store);
        restarted.clock.set(h.clock.instant().plus(Duration.ofMinutes(5)));
        restarted.broker.restore(restarted.engine.ledger());
        assertThat(restarted.broker.account().cash()).isEqualByComparingTo(cash);
        assertThat(restarted.held(SPY_CALL)).isEqualTo(6);

        restarted.quote(SPY_CALL, "1.70", "1.75");
        TickReport exit = restarted.run();
        assertThat(exit.notes()).noneMatch(n -> n.contains("ledger shows") || n.contains("unknown outcome"));
        assertThat(exit.actions()).singleElement().asString().startsWith("Sell 6");
        restarted.clock.advance(Duration.ofMinutes(1));
        restarted.run();
        assertThat(restarted.engine.ledger().entries()).filteredOn(e -> e.kind() == LedgerEntry.Kind.SELL).hasSize(1);
        assertThat(restarted.engine.ledger().summary().closedTrades()).hasSize(1);
    }

    @Test
    void aFillFromTheLastTickSurvivesARestartBeforeTheNextOne() {
        h.quote(SPY_CALL, "0.75", "0.80");
        h.ideas.add(Candidate.single("spy-1", SPY_CALL, "flow"));
        h.run(); // sends and fills the entry; nothing runs after it
        BigDecimal cash = h.broker.account().cash();
        assertThat(h.engine.ledger().entries()).filteredOn(e -> e.kind() == LedgerEntry.Kind.BUY).isNotEmpty();

        PaperHarness restarted = new PaperHarness(h.portfolio, FillModel.defaults(), h.store);
        restarted.clock.set(h.clock.instant().plus(Duration.ofMinutes(5)));
        restarted.broker.restore(restarted.engine.ledger());
        assertThat(restarted.broker.account().cash()).isEqualByComparingTo(cash);
        assertThat(restarted.held(SPY_CALL)).isEqualTo(6);
        TickReport next = restarted.run();
        assertThat(next.notes()).noneMatch(n -> n.contains("ledger shows") || n.contains("unknown outcome"));
    }
}
