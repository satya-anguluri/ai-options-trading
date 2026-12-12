package com.aioptionstrading.broker.alpaca;

import static com.aioptionstrading.broker.alpaca.AlpacaTestSupport.JSON;
import static com.aioptionstrading.broker.alpaca.AlpacaTestSupport.NOW;
import static com.aioptionstrading.broker.alpaca.AlpacaTestSupport.SECRET;
import static com.aioptionstrading.broker.alpaca.AlpacaTestSupport.broker;
import static com.aioptionstrading.broker.alpaca.AlpacaTestSupport.fixture;
import static com.aioptionstrading.broker.alpaca.AlpacaTestSupport.status;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.broker.BrokerAccount;
import com.aioptionstrading.broker.BrokerException;
import com.aioptionstrading.broker.BrokerFill;
import com.aioptionstrading.broker.BrokerOptionContract;
import com.aioptionstrading.broker.BrokerOrder;
import com.aioptionstrading.broker.BrokerOrderRequest;
import com.aioptionstrading.broker.BrokerPosition;
import com.aioptionstrading.broker.MarketClock;
import com.aioptionstrading.broker.OptionEvent;
import com.aioptionstrading.broker.OptionsLevel;
import com.aioptionstrading.broker.Replacement;
import com.aioptionstrading.broker.TradingDay;
import com.aioptionstrading.broker.alpaca.AlpacaTestSupport.FakeClock;
import com.aioptionstrading.broker.alpaca.AlpacaTestSupport.FakeHttp;
import com.aioptionstrading.market.ExerciseStyle;
import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.order.OrderStatus;
import com.aioptionstrading.order.OrderType;
import com.aioptionstrading.order.PositionEffect;
import com.aioptionstrading.order.TimeInForce;
import com.aioptionstrading.strategy.LegSide;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AlpacaPaperBrokerTest {

    private final FakeHttp http = new FakeHttp();
    private final FakeClock clock = new FakeClock(NOW);
    private final AlpacaPaperBroker broker = broker(http, clock);

    private static final OccSymbol LONG_CALL = OccSymbol.parse("SPY270115C00600000");
    private static final OccSymbol SHORT_CALL = OccSymbol.parse("SPY270115C00610000");

    @Test
    void readsTheAccountWithOptionsLevelsAndNoSettledCash() {
        http.thenFixture("account.json");

        BrokerAccount account = broker.account();

        assertThat(account.accountNumber()).isEqualTo("PA3TEST00001");
        assertThat(account.equity()).isEqualByComparingTo("31250.75");
        assertThat(account.cash()).isEqualByComparingTo("25000.00");
        assertThat(account.settledCash()).isNull();
        assertThat(account.optionsBuyingPower()).isEqualByComparingTo("24000.00");
        assertThat(account.optionsLevel()).isEqualTo(OptionsLevel.LONG);
        assertThat(account.optionsApprovedLevel()).isEqualTo(OptionsLevel.SPREADS);
        assertThat(account.canTrade()).isTrue();
        assertThat(account.readAt()).isEqualTo(NOW);
        assertThat(http.last().uri().toString()).isEqualTo("https://paper-api.alpaca.markets/v2/account");
    }

    @Test
    void sendsThePaperKeysInAlpacasHeaders() {
        http.thenFixture("account.json");
        broker.account();

        assertThat(http.last().headers())
                .containsEntry("APCA-API-KEY-ID", AlpacaTestSupport.KEY_ID)
                .containsEntry("APCA-API-SECRET-KEY", SECRET);
    }

    @Test
    void aBlockedAccountCannotTrade() {
        http.then(AlpacaTestSupport.ok(fixture("account.json").replace("\"trading_blocked\": false",
                "\"trading_blocked\": true")));

        assertThat(broker.account().canTrade()).isFalse();
    }

    @Test
    void readsPositionsWithSignedQuantitiesAndTheContractMultiplier() {
        http.thenFixture("positions.json").thenFixture("contract-aapl-call.json");

        List<BrokerPosition> positions = broker.positions();

        assertThat(positions).hasSize(2);
        BrokerPosition shares = positions.get(0);
        assertThat(shares.isOption()).isFalse();
        assertThat(shares.quantity()).isEqualTo(200); // 200.5 shares: the fraction can't cover a contract
        assertThat(shares.multiplier()).isEqualTo(1);
        BrokerPosition call = positions.get(1);
        assertThat(call.option()).isEqualTo(OccSymbol.parse("AAPL270115C00200000"));
        assertThat(call.quantity()).isEqualTo(-2);
        assertThat(call.multiplier()).isEqualTo(100);
        assertThat(http.sent.get(1).path()).isEqualTo("/v2/options/contracts/AAPL270115C00200000");
        assertThat(shares.availableQuantity()).isEqualTo(200);
        assertThat(call.availableQuantity()).isEqualTo(-2);
    }

    @Test
    void keepsWhatWorkingOrdersAlreadyReserveApartFromTheTotal() {
        http.then(AlpacaTestSupport.ok(fixture("positions.json").replace("\"qty_available\": \"-2\"",
                "\"qty_available\": \"0\""))).thenFixture("contract-aapl-call.json");

        BrokerPosition call = broker.positions().get(1);

        assertThat(call.quantity()).isEqualTo(-2);
        assertThat(call.availableQuantity()).isZero();
    }

    @Test
    void sendsASingleLegOrderWithItsClientOrderIdAndPositionIntent() throws Exception {
        http.thenFixture("order-single-new.json");

        BrokerOrder order = broker.submit(new BrokerOrderRequest("aiot-paper-0001", OrderType.LIMIT, TimeInForce.DAY,
                new BigDecimal("6.25"), 2, List.of(new BrokerOrderRequest.Leg(
                        OccSymbol.parse("AAPL270115C00200000"), LegSide.BUY, PositionEffect.OPEN, 1))));

        assertThat(order.side()).isEqualTo("buy");
        assertThat(order.positionIntent()).isEqualTo("buy_to_open");
        assertThat(http.last().method()).isEqualTo("POST");
        assertThat(http.last().path()).isEqualTo("/v2/orders");
        JsonNode body = JSON.readTree(http.last().body());
        assertThat(body.get("client_order_id").asText()).isEqualTo("aiot-paper-0001");
        assertThat(body.get("symbol").asText()).isEqualTo("AAPL270115C00200000");
        assertThat(body.get("qty").asText()).isEqualTo("2");
        assertThat(body.get("side").asText()).isEqualTo("buy");
        assertThat(body.get("position_intent").asText()).isEqualTo("buy_to_open");
        assertThat(body.get("type").asText()).isEqualTo("limit");
        assertThat(body.get("time_in_force").asText()).isEqualTo("day");
        assertThat(body.get("limit_price").asText()).isEqualTo("6.25");
        assertThat(body.has("order_class")).isFalse();
        assertThat(http.last().headers()).containsEntry("Content-Type", "application/json");

        assertThat(order.brokerOrderId()).isEqualTo("61e69015-8549-4bfd-b9c3-01e75843f47d");
        assertThat(order.brokerStatus()).isEqualTo("accepted");
        assertThat(order.status()).isEqualTo(OrderStatus.SUBMITTED);
        assertThat(order.legs()).isEmpty();
    }

    @Test
    void sendsASpreadAsOneMultiLegOrderWithASignedNetPrice() throws Exception {
        http.thenFixture("order-mleg-partial.json");

        broker.submit(spread(new BigDecimal("1.90")));

        JsonNode body = JSON.readTree(http.last().body());
        assertThat(body.get("order_class").asText()).isEqualTo("mleg");
        assertThat(body.get("qty").asText()).isEqualTo("3");
        assertThat(body.get("limit_price").asText()).isEqualTo("1.90");
        assertThat(body.has("symbol")).isFalse();
        assertThat(body.get("legs")).hasSize(2);
        JsonNode first = body.get("legs").get(0);
        assertThat(first.get("symbol").asText()).isEqualTo("SPY270115C00600000");
        assertThat(first.get("ratio_qty").asText()).isEqualTo("1");
        assertThat(first.get("side").asText()).isEqualTo("buy");
        assertThat(first.get("position_intent").asText()).isEqualTo("buy_to_open");
        assertThat(body.get("legs").get(1).get("position_intent").asText()).isEqualTo("sell_to_open");
    }

    @Test
    void readsAMultiLegOrderWithItsLegOrders() {
        http.thenFixture("order-mleg-partial.json");

        BrokerOrder order = broker.order("9f8e7d6c-0000-4000-8000-00000000e001").orElseThrow();

        assertThat(http.last().query()).isEqualTo("nested=true");
        assertThat(order.status()).isEqualTo(OrderStatus.PARTIALLY_FILLED);
        assertThat(order.symbol()).isNull();
        assertThat(order.filledQuantity()).isEqualTo(1);
        assertThat(order.legs()).extracting(BrokerOrder.LegOrder::symbol)
                .containsExactly("SPY270115C00600000", "SPY270115C00610000");
        assertThat(order.executionOrderIds()).hasSize(3);
    }

    @Test
    void anOrderTheBrokerNeverReceivedIsEmptyWhenLookedUpByClientOrderId() {
        http.then(status(404, "{\"code\":40410000,\"message\":\"order not found\"}"));

        Optional<BrokerOrder> found = broker.orderByClientOrderId("aiot-paper-0009");

        assertThat(found).isEmpty();
        assertThat(http.last().path()).isEqualTo("/v2/orders:by_client_order_id");
        assertThat(http.last().query()).isEqualTo("client_order_id=aiot-paper-0009");
    }

    @Test
    void aMultiLegOrderFoundByClientOrderIdWithoutLegsIsReadAgainWithThem() {
        String withoutLegs = fixture("order-mleg-partial.json").replaceAll("(?s)\"legs\": \\[.*\\]", "\"legs\": null");
        http.then(AlpacaTestSupport.ok(withoutLegs)).thenFixture("order-mleg-partial.json");

        BrokerOrder order = broker.orderByClientOrderId("aiot-paper-0002").orElseThrow();

        assertThat(order.legs()).hasSize(2);
        assertThat(http.last().path()).isEqualTo("/v2/orders/9f8e7d6c-0000-4000-8000-00000000e001");
    }

    @Test
    void listsOpenOrdersNewestFirstWithLegs() {
        http.thenFixture("orders-open.json");

        List<BrokerOrder> orders = broker.openOrders();

        assertThat(orders).hasSize(2);
        assertThat(http.last().query()).contains("status=open").contains("nested=true")
                .contains("asset_class=us_option");
    }

    @Test
    void openOrdersIgnoreFractionalShareAndCryptoOrdersInTheSameAccount() throws Exception {
        JsonNode options = JSON.readTree(fixture("orders-open.json"));
        String mixed = "[" + options.get(0) + ","
                + "{\"id\":\"s-1\",\"client_order_id\":\"manual-1\",\"symbol\":\"AAPL\","
                + "\"asset_class\":\"us_equity\",\"qty\":\"0.5\",\"filled_qty\":\"0\",\"status\":\"new\"},"
                + "{\"id\":\"c-1\",\"client_order_id\":\"manual-2\",\"symbol\":\"BTC/USD\","
                + "\"asset_class\":\"crypto\",\"qty\":\"0.0012\",\"filled_qty\":\"0.0003\",\"status\":\"partially_filled\"},"
                + options.get(1) + "]";
        http.then(AlpacaTestSupport.ok(mixed));

        List<BrokerOrder> orders = broker.openOrders();

        assertThat(orders).extracting(BrokerOrder::clientOrderId)
                .containsExactly(options.get(0).get("client_order_id").asText(),
                        options.get(1).get("client_order_id").asText());
    }

    @Test
    void anAcceptedOrderWhoseReplyCannotBeReadHasAnUnknownOutcome() {
        BrokerOrderRequest request = new BrokerOrderRequest("aiot-paper-0001", OrderType.LIMIT, TimeInForce.DAY,
                new BigDecimal("6.25"), 2, List.of(new BrokerOrderRequest.Leg(
                        OccSymbol.parse("AAPL270115C00200000"), LegSide.BUY, PositionEffect.OPEN, 1)));
        http.then(AlpacaTestSupport.ok(""))
                .then(AlpacaTestSupport.ok("{not json"))
                .then(AlpacaTestSupport.ok("{\"status\":\"accepted\"}"));

        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(() -> broker.submit(request))
                    .isInstanceOf(BrokerException.OutcomeUnknown.class);
        }
        assertThat(http.sent).hasSize(3).allMatch(s -> s.method().equals("POST"));
    }

    @Test
    void anAcceptedReplacementWhoseReplyCannotBeReadHasAnUnknownOutcome() {
        http.thenFixture("order-single-new.json").then(AlpacaTestSupport.ok(""));

        assertThatThrownBy(() -> broker.replace("61e69015-8549-4bfd-b9c3-01e75843f47d",
                new Replacement("aiot-paper-0001-r1", null, new BigDecimal("6.40"), null)))
                .isInstanceOf(BrokerException.OutcomeUnknown.class);
        assertThat(http.last().method()).isEqualTo("PATCH");
    }

    @Test
    void anUnreadableReplyToAReadIsStillJustUnavailable() {
        http.then(AlpacaTestSupport.ok("{not json"));

        assertThatThrownBy(broker::account).isInstanceOf(BrokerException.Unavailable.class)
                .isNotInstanceOf(BrokerException.OutcomeUnknown.class);
    }

    @Test
    void replacesASingleLegOrderUnderANewClientOrderId() throws Exception {
        String replaced = fixture("order-single-new.json")
                .replace("61e69015-8549-4bfd-b9c3-01e75843f47d", "7aa1b2c3-0000-4000-8000-00000000f001")
                .replace("aiot-paper-0001", "aiot-paper-0001-r1")
                .replace("\"replaces\": null", "\"replaces\": \"61e69015-8549-4bfd-b9c3-01e75843f47d\"");
        http.thenFixture("order-single-new.json").then(AlpacaTestSupport.ok(replaced));

        BrokerOrder order = broker.replace("61e69015-8549-4bfd-b9c3-01e75843f47d",
                new Replacement("aiot-paper-0001-r1", null, new BigDecimal("6.40"), null));

        assertThat(http.last().method()).isEqualTo("PATCH");
        assertThat(http.last().path()).isEqualTo("/v2/orders/61e69015-8549-4bfd-b9c3-01e75843f47d");
        JsonNode body = JSON.readTree(http.last().body());
        assertThat(body.get("client_order_id").asText()).isEqualTo("aiot-paper-0001-r1");
        assertThat(body.get("limit_price").asText()).isEqualTo("6.40");
        assertThat(body.has("qty")).isFalse();
        assertThat(order.replaces()).isEqualTo("61e69015-8549-4bfd-b9c3-01e75843f47d");
    }

    @Test
    void aReplacementThatOnlyChangesQuantityStillSendsTheLimitPrice() throws Exception {
        http.thenFixture("order-single-new.json").thenFixture("order-single-new.json");

        broker.replace("61e69015-8549-4bfd-b9c3-01e75843f47d", new Replacement("aiot-paper-0001-r2", 1, null, null));

        JsonNode body = JSON.readTree(http.last().body());
        assertThat(body.get("qty").asText()).isEqualTo("1");
        assertThat(body.get("limit_price").asText()).isEqualTo("6.25");
    }

    @Test
    void refusesToReplaceAMultiLegOrder() {
        http.thenFixture("order-mleg-partial.json");

        assertThatThrownBy(() -> broker.replace("9f8e7d6c-0000-4000-8000-00000000e001",
                new Replacement("aiot-paper-0002-r1", null, new BigDecimal("1.95"), null)))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("cancel it and send a new one");
        assertThat(http.sent).hasSize(1).allMatch(s -> s.method().equals("GET"));
    }

    @Test
    void cancelReportsWhetherTheOrderCouldStillBeCancelled() {
        http.then(status(204, "")).then(status(422, "{\"code\":42210000,\"message\":\"order is not cancelable\"}"));

        assertThat(broker.cancel("61e69015-8549-4bfd-b9c3-01e75843f47d")).isTrue();
        assertThat(http.last().method()).isEqualTo("DELETE");
        assertThat(broker.cancel("61e69015-8549-4bfd-b9c3-01e75843f47d")).isFalse();
    }

    @Test
    void readsPartialFillsOfEachLegOnce() {
        http.thenFixture("order-mleg-filled.json")
                .thenFixture("fills-parent.json").thenFixture("fills-leg-1.json").thenFixture("fills-leg-2.json");
        BrokerOrder order = broker.order("9f8e7d6c-0000-4000-8000-00000000e001").orElseThrow();

        List<BrokerFill> fills = broker.fills(order);

        assertThat(fills).hasSize(4);
        BrokerFill first = fills.get(0);
        assertThat(first.partial()).isTrue();
        assertThat(first.quantity()).isEqualTo(1);
        assertThat(first.cumulativeQuantity()).isEqualTo(1);
        assertThat(first.leavesQuantity()).isEqualTo(2);
        assertThat(first.price()).isEqualByComparingTo("7.10");
        assertThat(first.executedAt()).isEqualTo(Instant.parse("2026-12-14T15:06:10Z"));
        assertThat(fills).filteredOn(f -> !f.partial()).extracting(BrokerFill::leavesQuantity).containsOnly(0);
        assertThat(http.sent.get(2).path()).isEqualTo("/v2/account/activities/FILL");
        assertThat(http.sent.get(2).query()).contains("order_id=0d1e2f30-0000-4000-8000-0000000d0001");
    }

    @Test
    void aFillReportedUnderBothTheOrderAndItsLegIsCountedOnce() {
        http.thenFixture("order-mleg-filled.json")
                .thenFixture("fills-leg-1.json").thenFixture("fills-leg-1.json").thenFixture("fills-leg-2.json");
        BrokerOrder order = broker.order("9f8e7d6c-0000-4000-8000-00000000e001").orElseThrow();

        assertThat(broker.fills(order)).hasSize(4);
    }

    @Test
    void pagesThroughActivitiesUsingTheLastIdAsTheToken() throws Exception {
        StringBuilder page = new StringBuilder("[");
        for (int i = 0; i < 100; i++) {
            page.append(i == 0 ? "" : ",").append("{\"id\":\"p").append(i)
                    .append("\",\"activity_type\":\"DIV\",\"date\":\"2026-12-11\",\"net_amount\":\"1\"}");
        }
        page.append("]");
        http.then(AlpacaTestSupport.ok(page.toString())).thenFixture("activities-nta.json");

        List<OptionEvent> events = broker.optionEvents(Instant.parse("2026-12-10T00:00:00Z"));

        assertThat(events).hasSize(5);
        assertThat(http.sent.get(1).query()).contains("page_token=p99");
    }

    @Test
    void keepsOnlyOptionEventsAndNamesTheirKind() {
        http.thenFixture("activities-nta.json");

        List<OptionEvent> events = broker.optionEvents(Instant.parse("2026-12-10T00:00:00Z"));

        assertThat(http.last().query()).contains("category=non_trade_activity").contains("after=2026-12-10T00%3A00%3A00Z");
        assertThat(events).extracting(OptionEvent::type).containsExactly(OptionEvent.Type.ASSIGNMENT,
                OptionEvent.Type.UNDERLYING_TRADE, OptionEvent.Type.EXPIRATION, OptionEvent.Type.EXERCISE,
                OptionEvent.Type.EXERCISE);
        OptionEvent assignment = events.get(0);
        assertThat(assignment.symbol()).isEqualTo("AAPL261211C00190000");
        assertThat(assignment.quantity()).isEqualByComparingTo("2");
        OptionEvent trade = events.get(1);
        assertThat(trade.quantity()).isEqualByComparingTo("-200");
        assertThat(trade.netAmount()).isEqualByComparingTo("38000");
        assertThat(trade.price()).isEqualByComparingTo("190");
        assertThat(events.get(4).date()).isEqualTo(LocalDate.of(2026, 12, 11));
    }

    @Test
    void readsTheMarketClock() {
        http.thenFixture("clock.json");

        MarketClock market = broker.clock();

        assertThat(market.open()).isTrue();
        assertThat(market.nextClose()).isEqualTo(Instant.parse("2026-12-14T21:00:00Z"));
    }

    @Test
    void readsTheCalendarInNewYorkTimeIncludingEarlyCloses() {
        http.thenFixture("calendar.json");

        List<TradingDay> days = broker.calendar(LocalDate.of(2026, 11, 25), LocalDate.of(2026, 11, 27));

        assertThat(http.last().query()).isEqualTo("start=2026-11-25&end=2026-11-27");
        assertThat(days).hasSize(2);
        assertThat(days.get(0).isEarlyClose()).isFalse();
        TradingDay blackFriday = days.get(1);
        assertThat(blackFriday.isEarlyClose()).isTrue();
        assertThat(blackFriday.close().toLocalTime()).isEqualTo(LocalTime.of(13, 0));
        assertThat(blackFriday.close().toInstant()).isEqualTo(Instant.parse("2026-11-27T18:00:00Z"));
        assertThat(blackFriday.settlementDate()).isEqualTo(LocalDate.of(2026, 11, 30));
    }

    @Test
    void readsEveryPageOfOptionContracts() {
        http.thenFixture("contracts-page-1.json").thenFixture("contracts-page-2.json");

        List<BrokerOptionContract> contracts = broker.optionContracts("spy", LocalDate.of(2027, 1, 1),
                LocalDate.of(2027, 1, 31));

        assertThat(contracts).extracting(BrokerOptionContract::symbol).containsExactly(LONG_CALL, SHORT_CALL);
        BrokerOptionContract first = contracts.get(0);
        assertThat(first.wholeMultiplier()).isEqualTo(100);
        assertThat(first.style()).isEqualTo(ExerciseStyle.AMERICAN);
        assertThat(first.openInterest()).isEqualTo(1200L);
        assertThat(http.sent.get(0).query()).contains("underlying_symbols=SPY").doesNotContain("page_token");
        assertThat(http.sent.get(1).query()).contains("page_token=MTIz");
    }

    @Test
    void aRefusedOrderSaysWhyWithoutTheKeys() {
        http.then(status(403, fixture("error-insufficient-bp.json")));

        assertThatThrownBy(() -> broker.submit(spread(new BigDecimal("1.90"))))
                .isInstanceOf(BrokerException.Rejected.class)
                .hasMessageContaining("insufficient options buying power")
                .hasMessageNotContaining(SECRET)
                .hasMessageNotContaining(AlpacaTestSupport.KEY_ID);
    }

    @Test
    void refusesIdsThatCouldChangeThePath() {
        assertThatThrownBy(() -> broker.cancel("../account")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> broker.optionContracts("SPY/../x", LocalDate.now(), LocalDate.now()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(http.sent).isEmpty();
    }

    @Test
    void mapsEveryDocumentedAlpacaStatus() {
        assertThat(AlpacaPaperBroker.status("new", 0)).isEqualTo(OrderStatus.SUBMITTED);
        assertThat(AlpacaPaperBroker.status("accepted", 0)).isEqualTo(OrderStatus.SUBMITTED);
        assertThat(AlpacaPaperBroker.status("pending_new", 0)).isEqualTo(OrderStatus.SUBMITTED);
        assertThat(AlpacaPaperBroker.status("done_for_day", 1)).isEqualTo(OrderStatus.PARTIALLY_FILLED);
        assertThat(AlpacaPaperBroker.status("pending_replace", 0)).isEqualTo(OrderStatus.SUBMITTED);
        assertThat(AlpacaPaperBroker.status("partially_filled", 2)).isEqualTo(OrderStatus.PARTIALLY_FILLED);
        assertThat(AlpacaPaperBroker.status("filled", 3)).isEqualTo(OrderStatus.FILLED);
        assertThat(AlpacaPaperBroker.status("pending_cancel", 0)).isEqualTo(OrderStatus.PENDING_CANCEL);
        assertThat(AlpacaPaperBroker.status("canceled", 0)).isEqualTo(OrderStatus.CANCELED);
        assertThat(AlpacaPaperBroker.status("replaced", 0)).isEqualTo(OrderStatus.CANCELED);
        assertThat(AlpacaPaperBroker.status("expired", 0)).isEqualTo(OrderStatus.EXPIRED);
        assertThat(AlpacaPaperBroker.status("rejected", 0)).isEqualTo(OrderStatus.REJECTED);
        assertThat(AlpacaPaperBroker.status("something_new", 0)).isEqualTo(OrderStatus.UNKNOWN);
        assertThat(AlpacaPaperBroker.status(null, 0)).isEqualTo(OrderStatus.UNKNOWN);
    }

    @Test
    void declaresWhatItDoesNotSupport() {
        assertThat(broker.capabilities().paper()).isTrue();
        assertThat(broker.capabilities().maxLegs()).isEqualTo(4);
        assertThat(broker.capabilities().multiLegReplace()).isFalse();
        assertThat(broker.capabilities().reportsSettledCash()).isFalse();
        assertThat(broker.capabilities().unsupported()).anyMatch(s -> s.startsWith("Live trading"));
    }

    static BrokerOrderRequest spread(BigDecimal netDebit) {
        return new BrokerOrderRequest("aiot-paper-0002", OrderType.LIMIT, TimeInForce.DAY, netDebit, 3, List.of(
                new BrokerOrderRequest.Leg(LONG_CALL, LegSide.BUY, PositionEffect.OPEN, 1),
                new BrokerOrderRequest.Leg(SHORT_CALL, LegSide.SELL, PositionEffect.OPEN, 1)));
    }
}
