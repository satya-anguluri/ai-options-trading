package com.aioptionstrading.broker;

import com.aioptionstrading.order.OrderStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * An order as the broker reports it.
 *
 * @param brokerStatus the broker's own status word, kept for the audit trail
 * @param status       the platform status it maps to
 * @param replaces     the broker id of the order this one replaced, if any
 * @param replacedBy   the broker id of the order that replaced this one, if any
 * @param legs         the leg orders of a multi-leg order, each with its own broker id; empty for
 *                     a single-leg order
 * @param side         for a single-leg order, {@code buy} or {@code sell} as the broker reports it;
 *                     {@code null} when not known or for a multi-leg order
 * @param positionIntent for a single-leg order, the broker's position intent such as
 *                     {@code sell_to_open}; {@code null} when not known or for a multi-leg order
 */
public record BrokerOrder(
        String brokerOrderId,
        String clientOrderId,
        String symbol,
        String brokerStatus,
        OrderStatus status,
        int quantity,
        int filledQuantity,
        BigDecimal filledAvgPrice,
        BigDecimal limitPrice,
        String replaces,
        String replacedBy,
        Instant submittedAt,
        Instant updatedAt,
        List<LegOrder> legs,
        String side,
        String positionIntent) {

    /** An order whose side and position intent are not known, or that has several legs. */
    public BrokerOrder(String brokerOrderId, String clientOrderId, String symbol, String brokerStatus,
            OrderStatus status, int quantity, int filledQuantity, BigDecimal filledAvgPrice, BigDecimal limitPrice,
            String replaces, String replacedBy, Instant submittedAt, Instant updatedAt, List<LegOrder> legs) {
        this(brokerOrderId, clientOrderId, symbol, brokerStatus, status, quantity, filledQuantity, filledAvgPrice,
                limitPrice, replaces, replacedBy, submittedAt, updatedAt, legs, null, null);
    }

    public BrokerOrder {
        Objects.requireNonNull(brokerOrderId, "brokerOrderId");
        Objects.requireNonNull(clientOrderId, "clientOrderId");
        Objects.requireNonNull(status, "status");
        legs = legs == null ? List.of() : List.copyOf(legs);
    }

    /** One leg of a multi-leg order. */
    public record LegOrder(String brokerOrderId, String symbol, String side, String positionIntent,
            int ratio, int filledQuantity, BigDecimal filledAvgPrice) {
    }

    /**
     * The broker order ids that executions may be booked against: the order itself and, for a
     * multi-leg order, each leg order.
     */
    public List<String> executionOrderIds() {
        List<String> ids = new java.util.ArrayList<>();
        ids.add(brokerOrderId);
        legs.forEach(l -> ids.add(l.brokerOrderId()));
        return List.copyOf(ids);
    }
}
