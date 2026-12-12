package com.aioptionstrading.broker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.account.TradingMode;
import com.aioptionstrading.order.IllegalOrderTransitionException;
import com.aioptionstrading.order.OrderStatus;
import com.aioptionstrading.order.OrderType;
import com.aioptionstrading.order.TimeInForce;
import com.aioptionstrading.order.TradeOrder;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class OrderSyncTest {

    private static final Instant T0 = Instant.parse("2026-12-14T15:00:00Z");
    private static final Instant T1 = T0.plusSeconds(60);

    private static TradeOrder order() {
        return new TradeOrder(1L, TradingMode.PAPER, "aiot-9", OrderType.LIMIT, TimeInForce.DAY,
                new BigDecimal("1.90"), 3, T0);
    }

    private static BrokerOrder reported(String clientId, OrderStatus status, int filled) {
        return new BrokerOrder("b-9", clientId, null, status.name().toLowerCase(), status, 3, filled, null,
                new BigDecimal("1.90"), null, null, T0, T1, List.of());
    }

    @Test
    void recordsTheBrokerIdAndMovesANewOrderThroughSubmittedToFilled() {
        TradeOrder order = order();

        assertThat(OrderSync.apply(order, reported("aiot-9", OrderStatus.FILLED, 3), T1)).isTrue();

        assertThat(order.getBrokerOrderId()).isEqualTo("b-9");
        assertThat(order.getStatus()).isEqualTo(OrderStatus.FILLED);
        assertThat(order.getSubmittedAt()).isEqualTo(T1);
    }

    @Test
    void followsPartialFillsToTheEnd() {
        TradeOrder order = order();

        OrderSync.apply(order, reported("aiot-9", OrderStatus.SUBMITTED, 0), T1);
        OrderSync.apply(order, reported("aiot-9", OrderStatus.PARTIALLY_FILLED, 1), T1);
        assertThat(OrderSync.apply(order, reported("aiot-9", OrderStatus.PARTIALLY_FILLED, 2), T1)).isFalse();
        OrderSync.apply(order, reported("aiot-9", OrderStatus.FILLED, 3), T1);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.FILLED);
    }

    @Test
    void aStatusTheBrokerCouldNotNameLeavesTheOrderAsItWas() {
        TradeOrder order = order();
        OrderSync.apply(order, reported("aiot-9", OrderStatus.SUBMITTED, 0), T1);

        assertThat(OrderSync.apply(order, reported("aiot-9", OrderStatus.UNKNOWN, 0), T1)).isFalse();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.SUBMITTED);
    }

    @Test
    void anOrderMarkedUnknownIsResolvedByWhatTheBrokerReports() {
        TradeOrder order = order();
        order.transitionTo(OrderStatus.UNKNOWN, T0);

        OrderSync.apply(order, reported("aiot-9", OrderStatus.PARTIALLY_FILLED, 1), T1);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PARTIALLY_FILLED);
    }

    @Test
    void refusesAnotherOrdersReport() {
        assertThatThrownBy(() -> OrderSync.apply(order(), reported("someone-else", OrderStatus.FILLED, 3), T1))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aFinishedOrderCannotBeReopened() {
        TradeOrder order = order();
        OrderSync.apply(order, reported("aiot-9", OrderStatus.FILLED, 3), T1);

        assertThatThrownBy(() -> OrderSync.apply(order, reported("aiot-9", OrderStatus.CANCELED, 3), T1))
                .isInstanceOf(IllegalOrderTransitionException.class);
    }
}
