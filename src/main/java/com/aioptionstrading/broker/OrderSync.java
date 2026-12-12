package com.aioptionstrading.broker;

import com.aioptionstrading.order.OrderStatus;
import com.aioptionstrading.order.TradeOrder;
import java.time.Instant;
import java.util.Objects;

/**
 * Brings a platform order up to date with what the broker reports, moving it through the order
 * lifecycle one allowed step at a time.
 */
public final class OrderSync {

    private OrderSync() {
    }

    /**
     * Applies {@code reported} to {@code order}. Returns true if anything changed. A new order the
     * broker already reports as filled goes through {@link OrderStatus#SUBMITTED} on the way, since
     * the lifecycle has no direct step from new to filled.
     *
     * @throws IllegalStateException if the broker's order belongs to another client order id
     */
    public static boolean apply(TradeOrder order, BrokerOrder reported, Instant now) {
        Objects.requireNonNull(order, "order");
        Objects.requireNonNull(reported, "reported");
        if (!order.getClientOrderId().equals(reported.clientOrderId())) {
            throw new IllegalStateException("Broker order " + reported.brokerOrderId() + " belongs to "
                    + reported.clientOrderId() + ", not " + order.getClientOrderId());
        }
        boolean changed = false;
        if (order.getBrokerOrderId() == null) {
            order.recordBrokerOrderId(reported.brokerOrderId());
            changed = true;
        }
        OrderStatus next = reported.status();
        OrderStatus current = order.getStatus();
        if (next == current || next == OrderStatus.UNKNOWN) {
            // Same state (a further partial fill shows in the fills, not the status), or the
            // broker's word is unclear: keep the last known state.
            return changed;
        }
        if (!current.canTransitionTo(next) && OrderStatus.SUBMITTED.canTransitionTo(next)
                && current.canTransitionTo(OrderStatus.SUBMITTED)) {
            order.transitionTo(OrderStatus.SUBMITTED, now);
        }
        order.transitionTo(next, now);
        return true;
    }
}
