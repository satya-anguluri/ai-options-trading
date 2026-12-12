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
        List<LegOrder> legs) {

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
