package com.aioptionstrading.paper;

import static com.aioptionstrading.paper.PaperHarness.MONDAY;
import static com.aioptionstrading.paper.PaperHarness.SPY_CALL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.broker.BrokerException;
import com.aioptionstrading.broker.BrokerOrder;
import com.aioptionstrading.broker.BrokerOrderRequest;
import com.aioptionstrading.broker.OptionEvent;
import com.aioptionstrading.broker.Replacement;
import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.order.OrderStatus;
import com.aioptionstrading.order.OrderType;
import com.aioptionstrading.order.PositionEffect;
import com.aioptionstrading.order.TimeInForce;
import com.aioptionstrading.strategy.LegSide;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class SimulatedPaperBrokerTest {

    private final PaperHarness h = new PaperHarness();

    @Test
    void aLimitBuyRestsUntilTheAskReachesIt() {
        h.quote(SPY_CALL, "0.85", "0.90");
        BrokerOrder order = h.broker.submit(buy("b1", "0.80", 2));
        assertThat(order.status()).isEqualTo(OrderStatus.SUBMITTED);

        h.quote(SPY_CALL, "0.75", "0.78");
        h.broker.match();
        BrokerOrder filled = h.broker.order(order.brokerOrderId()).orElseThrow();
        assertThat(filled.status()).isEqualTo(OrderStatus.FILLED);
        assertThat(filled.filledAvgPrice()).isEqualByComparingTo("0.78"); // the ask, not the limit
        assertThat(h.broker.account().cash()).isEqualByComparingTo("4842.70"); // 5000 - 156 - 1.30
    }

    @Test
    void refusesWhatThePaperAccountCannotDo() {
        h.quote(SPY_CALL, "0.75", "0.80");
        h.broker.submit(buy("b1", "0.80", 1));
        assertThatThrownBy(() -> h.broker.submit(buy("b1", "0.80", 1)))
                .isInstanceOf(BrokerException.Rejected.class).hasMessageContaining("already used");
        assertThatThrownBy(() -> h.broker.submit(sell("s1", "0.75", 2)))
                .isInstanceOf(BrokerException.Rejected.class).hasMessageContaining("needs that many held");
        assertThatThrownBy(() -> h.broker.submit(buy("b2", "0.80", 100)))
                .isInstanceOf(BrokerException.Rejected.class).hasMessageContaining("buying power");
        assertThatThrownBy(() -> h.broker.submit(new BrokerOrderRequest("s2", OrderType.LIMIT, TimeInForce.DAY,
                new BigDecimal("0.75"), 1,
                List.of(new BrokerOrderRequest.Leg(SPY_CALL, LegSide.SELL, PositionEffect.OPEN, 1)))))
                .isInstanceOf(BrokerException.Rejected.class).hasMessageContaining("sell options to open");
    }

    @Test
    void dayOrdersExpireAtTheCloseAndMarketOrdersNeedTheSession() {
        h.quote(SPY_CALL, "0.85", "0.90");
        BrokerOrder order = h.broker.submit(buy("b1", "0.80", 1));
        h.moveTo(MONDAY, 16, 1);
        h.broker.match();
        assertThat(h.broker.order(order.brokerOrderId()).orElseThrow().status()).isEqualTo(OrderStatus.EXPIRED);
        assertThat(h.broker.account().optionsBuyingPower()).isEqualByComparingTo("5000");

        assertThatThrownBy(() -> h.broker.submit(new BrokerOrderRequest("m1", OrderType.MARKET, TimeInForce.DAY, null,
                1, List.of(new BrokerOrderRequest.Leg(SPY_CALL, LegSide.BUY, PositionEffect.OPEN, 1)))))
                .isInstanceOf(BrokerException.Rejected.class).hasMessageContaining("during the session");
        assertThat(h.broker.clock().open()).isFalse();
        assertThat(h.broker.clock().nextOpen()).isEqualTo(PaperHarness.at(MONDAY.plusDays(1), 9, 30));
    }

    @Test
    void inTheMoneyContractsSettleForIntrinsicValue() {
        OccSymbol weekly = new OccSymbol("SPY", LocalDate.of(2026, 12, 18), OptionRight.CALL, new BigDecimal("600"));
        h.quote(weekly, "0.75", "0.80");
        h.broker.submit(new BrokerOrderRequest("b1", OrderType.LIMIT, TimeInForce.DAY, new BigDecimal("0.80"), 2,
                List.of(new BrokerOrderRequest.Leg(weekly, LegSide.BUY, PositionEffect.OPEN, 1))));
        h.quotes.underlying("SPY", "603.50");

        h.moveTo(LocalDate.of(2026, 12, 18), 15, 0);
        h.broker.match();
        assertThat(h.broker.positions()).hasSize(1);
        h.moveTo(LocalDate.of(2026, 12, 18), 16, 0);
        h.broker.match();

        assertThat(h.broker.positions()).isEmpty();
        assertThat(h.broker.optionEvents(null)).singleElement().satisfies(e -> {
            assertThat(e.type()).isEqualTo(OptionEvent.Type.EXERCISE);
            assertThat(e.netAmount()).isEqualByComparingTo("700"); // 3.50 x 2 x 100
        });
        assertThat(h.broker.account().cash()).isEqualByComparingTo("5538.70"); // 5000 - 161.30 + 700
    }

    @Test
    void partialFillsFollowTheFillModel() {
        PaperHarness thin = new PaperHarness(thinPortfolio(), new FillModel(new BigDecimal("0.65"), 1));
        thin.quote(SPY_CALL, "0.75", "0.80");
        BrokerOrder order = thin.broker.submit(buy("b1", "0.80", 3));
        assertThat(order.filledQuantity()).isEqualTo(1);
        assertThat(order.status()).isEqualTo(OrderStatus.PARTIALLY_FILLED);
        thin.clock.advance(Duration.ofMinutes(1));
        thin.broker.match();
        thin.broker.match();
        BrokerOrder done = thin.broker.order(order.brokerOrderId()).orElseThrow();
        assertThat(done.status()).isEqualTo(OrderStatus.FILLED);
        assertThat(thin.broker.fills(done)).hasSize(3).last()
                .satisfies(f -> assertThat(f.partial()).isFalse());
    }

    @Test
    void aReplacementIsCheckedLikeANewOrderAndARefusalLeavesTheOriginalWorking() {
        h.quote(SPY_CALL, "0.75", "0.90");
        BrokerOrder resting = h.broker.submit(buy("b1", "0.80", 3));
        h.broker.submit(buy("b2", "0.10", 1));

        assertThatThrownBy(() -> h.broker.replace(resting.brokerOrderId(),
                new Replacement("b1-r", 100, null, null)))
                .isInstanceOf(BrokerException.Rejected.class).hasMessageContaining("buying power");
        assertThatThrownBy(() -> h.broker.replace(resting.brokerOrderId(), new Replacement("b2", 2, null, null)))
                .isInstanceOf(BrokerException.Rejected.class).hasMessageContaining("already used");
        assertThat(h.broker.order(resting.brokerOrderId()).orElseThrow().status()).isEqualTo(OrderStatus.SUBMITTED);

        // Its own reservation is not counted against it: the same cost at a new price is fine.
        BrokerOrder replaced = h.broker.replace(resting.brokerOrderId(),
                new Replacement("b1-r", 3, new BigDecimal("0.85"), null));
        assertThat(replaced.clientOrderId()).isEqualTo("b1-r");
    }

    @Test
    void aSettlementDelayedByAnOutageStillUsesThePriceAtTheClose() {
        OccSymbol weekly = new OccSymbol("SPY", LocalDate.of(2026, 12, 18), OptionRight.CALL, new BigDecimal("600"));
        h.quote(weekly, "0.75", "0.80");
        h.broker.submit(new BrokerOrderRequest("b1", OrderType.LIMIT, TimeInForce.DAY, new BigDecimal("0.80"), 2,
                List.of(new BrokerOrderRequest.Leg(weekly, LegSide.BUY, PositionEffect.OPEN, 1))));
        h.quotes.underlying("SPY", "603.50", PaperHarness.at(LocalDate.of(2026, 12, 18), 15, 0));
        h.quotes.underlying("SPY", "650.00", PaperHarness.at(LocalDate.of(2026, 12, 21), 9, 30));

        h.broker.setOutage(true);
        h.moveTo(LocalDate.of(2026, 12, 18), 16, 0);
        h.broker.match();
        h.broker.setOutage(false);
        h.moveTo(LocalDate.of(2026, 12, 21), 10, 0);
        h.broker.match();

        assertThat(h.broker.optionEvents(null)).singleElement()
                .satisfies(e -> assertThat(e.netAmount()).isEqualByComparingTo("700")); // 3.50, not 50.00
    }

    @Test
    void anOrderInAnExpiredContractNeverFills() {
        OccSymbol weekly = new OccSymbol("SPY", LocalDate.of(2026, 12, 18), OptionRight.CALL, new BigDecimal("600"));
        h.quote(weekly, "0.75", "0.80");
        BrokerOrder gtc = h.broker.submit(new BrokerOrderRequest("b1", OrderType.LIMIT, TimeInForce.GTC,
                new BigDecimal("0.50"), 2, List.of(new BrokerOrderRequest.Leg(weekly, LegSide.BUY,
                        PositionEffect.OPEN, 1))));

        h.moveTo(LocalDate.of(2026, 12, 21), 10, 0);
        h.quote(weekly, "0.40", "0.45"); // a stale quote that would be marketable
        h.broker.match();

        assertThat(h.broker.order(gtc.brokerOrderId()).orElseThrow().status()).isEqualTo(OrderStatus.EXPIRED);
        assertThat(h.broker.positions()).isEmpty();
        assertThatThrownBy(() -> h.broker.submit(new BrokerOrderRequest("b2", OrderType.LIMIT, TimeInForce.DAY,
                new BigDecimal("0.50"), 1, List.of(new BrokerOrderRequest.Leg(weekly, LegSide.BUY,
                        PositionEffect.OPEN, 1)))))
                .isInstanceOf(BrokerException.Rejected.class).hasMessageContaining("expired");
    }

    @Test
    void aWorkingMarketBuyHoldsItsCashAndNeverTakesTheAccountBelowZero() {
        PaperHarness thin = new PaperHarness(thinPortfolio(), new FillModel(new BigDecimal("0.65"), 1));
        thin.quote(SPY_CALL, "0.75", "0.80");
        BrokerOrder market = thin.broker.submit(new BrokerOrderRequest("m1", OrderType.MARKET, TimeInForce.DAY, null,
                6, List.of(new BrokerOrderRequest.Leg(SPY_CALL, LegSide.BUY, PositionEffect.OPEN, 1))));
        assertThat(market.filledQuantity()).isEqualTo(1);

        // 5 contracts at 80.65 are still held back for it.
        assertThatThrownBy(() -> thin.broker.submit(buy("b2", "0.80", 57)))
                .isInstanceOf(BrokerException.Rejected.class).hasMessageContaining("buying power");

        thin.quote(SPY_CALL, "29.95", "30.00");
        for (int i = 0; i < 5; i++) {
            thin.clock.advance(Duration.ofMinutes(1));
            thin.broker.match();
        }
        assertThat(thin.broker.account().cash()).isNotNegative();
        assertThat(thin.broker.order(market.brokerOrderId()).orElseThrow().filledQuantity()).isEqualTo(2);
    }

    private static PaperPortfolioConfig thinPortfolio() {
        return PaperPortfolioConfig.small();
    }

    private static BrokerOrderRequest buy(String id, String limit, int quantity) {
        return new BrokerOrderRequest(id, OrderType.LIMIT, TimeInForce.DAY, new BigDecimal(limit), quantity,
                List.of(new BrokerOrderRequest.Leg(SPY_CALL, LegSide.BUY, PositionEffect.OPEN, 1)));
    }

    private static BrokerOrderRequest sell(String id, String limit, int quantity) {
        return new BrokerOrderRequest(id, OrderType.LIMIT, TimeInForce.DAY, new BigDecimal(limit), quantity,
                List.of(new BrokerOrderRequest.Leg(SPY_CALL, LegSide.SELL, PositionEffect.CLOSE, 1)));
    }
}
