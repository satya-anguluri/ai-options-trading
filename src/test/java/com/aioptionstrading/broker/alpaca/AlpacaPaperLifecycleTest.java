package com.aioptionstrading.broker.alpaca;

import static com.aioptionstrading.broker.alpaca.AlpacaTestSupport.NOW;
import static com.aioptionstrading.broker.alpaca.AlpacaTestSupport.broker;
import static com.aioptionstrading.broker.alpaca.AlpacaTestSupport.status;
import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.account.TradingMode;
import com.aioptionstrading.broker.BrokerFill;
import com.aioptionstrading.broker.BrokerOrder;
import com.aioptionstrading.broker.BrokerOrderRequest;
import com.aioptionstrading.broker.OrderSubmission;
import com.aioptionstrading.broker.OrderSync;
import com.aioptionstrading.broker.alpaca.AlpacaTestSupport.FakeClock;
import com.aioptionstrading.broker.alpaca.AlpacaTestSupport.FakeHttp;
import com.aioptionstrading.order.OrderStatus;
import com.aioptionstrading.order.OrderType;
import com.aioptionstrading.order.TimeInForce;
import com.aioptionstrading.order.TradeOrder;
import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A replay of one paper spread from start to finish against recorded-shape responses: read the
 * account, check the order, send it, lose the reply, reconcile, follow it to filled and read its
 * fills. No network.
 */
class AlpacaPaperLifecycleTest {

    @Test
    void aDebitSpreadFromCheckToFills() {
        FakeHttp http = new FakeHttp()
                // submit: no order under this id yet, so it is checked against the account,
                // positions, working orders and clock read just before sending
                .then(status(404, "{\"message\":\"order not found\"}"))
                .then(AlpacaTestSupport.ok(AlpacaTestSupport.fixture("account.json")
                        .replace("\"options_trading_level\": 2", "\"options_trading_level\": 3")))
                .thenFixture("positions.json").thenFixture("contract-aapl-call.json")
                .then(AlpacaTestSupport.ok("[]"))
                .thenFixture("clock.json")
                // send: the reply is lost
                .thenFail(new SocketTimeoutException("read timed out"))
                // reconcile: the order did arrive and has started to fill
                .thenFixture("order-mleg-partial.json")
                // later poll: filled
                .thenFixture("order-mleg-filled.json")
                .thenFixture("fills-parent.json").thenFixture("fills-leg-1.json").thenFixture("fills-leg-2.json");
        FakeClock clock = new FakeClock(NOW);
        AlpacaPaperBroker broker = broker(http, clock);
        OrderSubmission submission = new OrderSubmission(broker, 3, Duration.ofSeconds(2), clock.sleeper(), clock);
        BrokerOrderRequest spread = AlpacaPaperBrokerTest.spread(new BigDecimal("1.90"));

        TradeOrder order = new TradeOrder(1L, TradingMode.PAPER, spread.clientOrderId(), OrderType.LIMIT,
                TimeInForce.DAY, spread.limitPrice(), spread.quantity(), clock.instant());
        OrderSubmission.Result result = submission.submit(spread);
        assertThat(result.how()).isEqualTo(OrderSubmission.How.RECONCILED);
        assertThat(http.sent).filteredOn(s -> s.method().equals("POST")).hasSize(1);

        OrderSync.apply(order, result.order(), clock.instant());
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PARTIALLY_FILLED);
        assertThat(order.getBrokerOrderId()).isEqualTo("9f8e7d6c-0000-4000-8000-00000000e001");

        BrokerOrder filled = broker.order(order.getBrokerOrderId()).orElseThrow();
        OrderSync.apply(order, filled, clock.instant());
        assertThat(order.getStatus()).isEqualTo(OrderStatus.FILLED);

        List<BrokerFill> fills = broker.fills(filled);
        assertThat(fills).hasSize(4);
        assertThat(fills.stream().filter(f -> f.symbol().equals("SPY270115C00600000")).mapToInt(BrokerFill::quantity)
                .sum()).isEqualTo(3);
        assertThat(fills.stream().filter(f -> f.symbol().equals("SPY270115C00610000")).mapToInt(BrokerFill::quantity)
                .sum()).isEqualTo(3);
    }

    @Test
    void anEmptyReplyToTheOrderIsReconciledNotResent() {
        FakeHttp http = new FakeHttp()
                .then(status(404, "{\"message\":\"order not found\"}"))
                .then(AlpacaTestSupport.ok(AlpacaTestSupport.fixture("account.json")
                        .replace("\"options_trading_level\": 2", "\"options_trading_level\": 3")))
                .then(AlpacaTestSupport.ok("[]"))
                .then(AlpacaTestSupport.ok("[]"))
                .thenFixture("clock.json")
                .then(AlpacaTestSupport.ok(""))
                .thenFixture("order-mleg-partial.json");
        FakeClock clock = new FakeClock(NOW);
        OrderSubmission submission = new OrderSubmission(broker(http, clock), 3, Duration.ofSeconds(2),
                clock.sleeper(), clock);

        OrderSubmission.Result result = submission.submit(AlpacaPaperBrokerTest.spread(new BigDecimal("1.90")));

        assertThat(result.how()).isEqualTo(OrderSubmission.How.RECONCILED);
        assertThat(http.sent).filteredOn(s -> s.method().equals("POST")).hasSize(1);
    }
}
