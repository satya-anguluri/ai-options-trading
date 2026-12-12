package com.aioptionstrading.reporting;

import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.broker.Broker;
import com.aioptionstrading.broker.BrokerAccount;
import com.aioptionstrading.broker.BrokerFill;
import com.aioptionstrading.broker.BrokerOrder;
import com.aioptionstrading.broker.BrokerOrderRequest;
import com.aioptionstrading.broker.BrokerPosition;
import com.aioptionstrading.broker.OptionsLevel;
import com.aioptionstrading.common.MarketTime;
import com.aioptionstrading.decision.EvidenceType;
import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.order.OrderType;
import com.aioptionstrading.order.PositionEffect;
import com.aioptionstrading.order.TimeInForce;
import com.aioptionstrading.paper.FillModel;
import com.aioptionstrading.paper.FixtureQuoteSource;
import com.aioptionstrading.paper.InMemoryLedgerStore;
import com.aioptionstrading.paper.PaperPortfolioConfig;
import com.aioptionstrading.paper.PaperSessionCalendar;
import com.aioptionstrading.paper.PerformanceLedger;
import com.aioptionstrading.paper.SimulatedPaperBroker;
import com.aioptionstrading.strategy.LegSide;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class PortfolioViewsTest {

    static final OccSymbol SPY = new OccSymbol("SPY", LocalDate.of(2027, 1, 15), OptionRight.CALL,
            new BigDecimal("600"));
    static final Instant NOW = LedgerFixtures.at(LocalDate.of(2026, 12, 14), 11);

    final FixtureQuoteSource quotes = new FixtureQuoteSource();
    final SimulatedPaperBroker broker = new SimulatedPaperBroker("a", new BigDecimal("5000"), quotes,
            PaperSessionCalendar.weekdays(), FillModel.defaults(), Clock.fixed(NOW, MarketTime.ZONE));
    final PerformanceLedger ledger = new PerformanceLedger("p5k", new BigDecimal("5000"), new InMemoryLedgerStore());

    @Test
    void showsPositionsRecoveredCapitalAndResidualRisk() {
        quotes.set(SPY, "0.75", "0.80", NOW);
        trade("b1", LegSide.BUY, PositionEffect.OPEN, "0.80", 6);
        quotes.set(SPY, "1.25", "1.30", NOW);
        trade("s1", LegSide.SELL, PositionEffect.CLOSE, "1.25", 3);
        trade("s2", LegSide.SELL, PositionEffect.CLOSE, "9.00", 1); // rests: shows as pending
        ledger.recordEquity(NOW, broker.account().equity());

        PortfolioView view = PortfolioViews.build(PaperPortfolioConfig.small(), broker, ledger,
                new BigDecimal("50"), NOW);

        assertThat(view.label()).isEqualTo(EvidenceType.PAPER);
        assertThat(view.positions()).singleElement().satisfies(p -> {
            assertThat(p.quantity()).isEqualTo(3);
            assertThat(p.avgCost()).isEqualByComparingTo("0.80");
            assertThat(p.mark()).isEqualByComparingTo("1.275");
            assertThat(p.unrealizedPnl()).isEqualByComparingTo("142.50"); // 382.50 value less 240 cost
            assertThat(p.recovered()).isEqualByComparingTo("373.05"); // 375 less 1.95 commission
            assertThat(p.residualRisk()).isEqualByComparingTo("110.85"); // 483.90 paid less 373.05 back
        });
        assertThat(view.realizedPnl()).isEqualByComparingTo("131.10"); // 373.05 less half of 483.90
        assertThat(view.pendingOrders()).singleElement().satisfies(o -> assertThat(o.clientOrderId()).isEqualTo("s2"));
        assertThat(view.equity()).isEqualByComparingTo("5271.65");
        assertThat(view.proposals()).singleElement().asString().contains("keep the $271.65 gain invested");
        assertThat(view.objective().today()).isEqualByComparingTo("271.65");
        assertThat(view.objective().disclaimer()).contains("does not make the system trade");

        PortfolioView setAside = PortfolioViews.build(PaperPortfolioConfig.small().withReinvest(false), broker,
                ledger, null, NOW);
        assertThat(setAside.proposals()).singleElement().asString().startsWith("Proposal: withdraw $271.65");
        assertThat(setAside.objective()).isNull();
    }

    @Test
    void marksUseEachPositionsMultiplierAndShortsAddNoResidualRisk() {
        Broker stub = Mockito.mock(Broker.class);
        Mockito.when(stub.account()).thenReturn(new BrokerAccount("a", "n", "USD", "ACTIVE", new BigDecimal("5000"),
                new BigDecimal("5000"), new BigDecimal("5000"), new BigDecimal("5000"), new BigDecimal("5000"),
                OptionsLevel.LONG, OptionsLevel.LONG, true, NOW));
        OccSymbol adjusted = new OccSymbol("SPY1", LocalDate.of(2027, 1, 15), OptionRight.CALL,
                new BigDecimal("600"));
        Mockito.when(stub.positions()).thenReturn(List.of(
                new BrokerPosition("SPY", null, 10, 1, new BigDecimal("590"), new BigDecimal("6000"),
                        new BigDecimal("5900")),
                new BrokerPosition(adjusted.compact(), adjusted, 2, 50, new BigDecimal("1.00"),
                        new BigDecimal("150"), new BigDecimal("100")),
                new BrokerPosition(SPY.compact(), SPY, -1, 100, new BigDecimal("1.00"), new BigDecimal("-120"),
                        new BigDecimal("-100"))));
        Mockito.when(stub.openOrders()).thenReturn(List.of());

        PortfolioView view = PortfolioViews.build(PaperPortfolioConfig.small(), stub, ledger, null, NOW);

        assertThat(view.positions()).extracting(PortfolioView.PositionLine::mark)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("600"), new BigDecimal("1.50"), new BigDecimal("1.20"));
        assertThat(view.positions().get(2).residualRisk()).isEqualByComparingTo("0");
        assertThat(view.positions().stream().map(PortfolioView.PositionLine::residualRisk)
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("6000"); // 5900 + 100, short adds 0
    }

    private void trade(String id, LegSide side, PositionEffect effect, String limit, int qty) {
        BrokerOrder order = broker.submit(new BrokerOrderRequest(id, OrderType.LIMIT, TimeInForce.DAY,
                new BigDecimal(limit), qty, List.of(new BrokerOrderRequest.Leg(SPY, side, effect, 1))));
        for (BrokerFill fill : broker.fills(order)) {
            ledger.recordFill(fill, new BigDecimal("0.65"));
        }
    }
}
