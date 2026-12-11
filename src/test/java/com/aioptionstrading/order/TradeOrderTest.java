package com.aioptionstrading.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.account.TradingMode;
import com.aioptionstrading.strategy.LegSide;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class TradeOrderTest {

    private static final Instant T0 = Instant.parse("2026-12-01T15:00:00Z");
    private static final Instant T1 = T0.plusSeconds(5);

    private TradeOrder limitOrder() {
        return new TradeOrder(1L, TradingMode.PAPER, "c-1", OrderType.LIMIT, TimeInForce.DAY, new BigDecimal("1.25"),
                2, T0);
    }

    @Test
    void followsTheHappyPath() {
        TradeOrder order = limitOrder();
        order.transitionTo(OrderStatus.SUBMITTED, T1);
        order.transitionTo(OrderStatus.PARTIALLY_FILLED, T1);
        order.transitionTo(OrderStatus.FILLED, T1);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.FILLED);
        assertThat(order.getSubmittedAt()).isEqualTo(T1);
        assertThat(order.getUpdatedAt()).isEqualTo(T1);
    }

    @Test
    void unknownOutcomeMustBeReconciledNotResubmitted() {
        TradeOrder order = limitOrder();
        order.transitionTo(OrderStatus.UNKNOWN, T1);

        assertThat(OrderStatus.UNKNOWN.canTransitionTo(OrderStatus.NEW)).isFalse();
        order.transitionTo(OrderStatus.FILLED, T1); // reconciliation found it filled
        assertThat(order.getStatus()).isEqualTo(OrderStatus.FILLED);
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"FILLED", "CANCELED", "REJECTED", "EXPIRED"})
    void terminalStatesAreFinal(OrderStatus terminal) {
        assertThat(terminal.isTerminal()).isTrue();
        for (OrderStatus next : OrderStatus.values()) {
            assertThat(terminal.canTransitionTo(next)).isFalse();
        }
    }

    @Test
    void refusesIllegalTransitions() {
        TradeOrder order = limitOrder();
        assertThatThrownBy(() -> order.transitionTo(OrderStatus.FILLED, T1))
                .isInstanceOf(IllegalOrderTransitionException.class);
        order.transitionTo(OrderStatus.CANCELED, T1);
        assertThatThrownBy(() -> order.transitionTo(OrderStatus.SUBMITTED, T1))
                .isInstanceOf(IllegalOrderTransitionException.class);
    }

    @Test
    void validatesPriceAgainstOrderType() {
        assertThatThrownBy(() -> new TradeOrder(1L, TradingMode.PAPER, "c", OrderType.LIMIT, TimeInForce.DAY, null, 1,
                T0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TradeOrder(1L, TradingMode.PAPER, "c", OrderType.MARKET, TimeInForce.DAY,
                BigDecimal.ONE, 1, T0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TradeOrder(1L, TradingMode.PAPER, "c", OrderType.MARKET, TimeInForce.DAY, null, 0,
                T0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void legsAreFixedOnceSubmitted() {
        TradeOrder order = limitOrder();
        order.addLeg(10L, 20L, LegSide.BUY, PositionEffect.OPEN, 1);
        order.addLeg(10L, 21L, LegSide.SELL, PositionEffect.OPEN, 1);
        order.transitionTo(OrderStatus.SUBMITTED, T1);

        assertThat(order.getLegs()).extracting(OrderLeg::getLegIndex).containsExactly(0, 1);
        assertThatThrownBy(() -> order.addLeg(10L, 22L, LegSide.BUY, PositionEffect.OPEN, 1))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void brokerOrderIdCannotChangeOnceKnown() {
        TradeOrder order = limitOrder();
        order.recordBrokerOrderId("b-1");
        order.recordBrokerOrderId("b-1");
        assertThatThrownBy(() -> order.recordBrokerOrderId("b-2")).isInstanceOf(IllegalStateException.class);
    }
}
