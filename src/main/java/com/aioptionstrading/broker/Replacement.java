package com.aioptionstrading.broker;

import com.aioptionstrading.order.TimeInForce;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * Changes to an open order. A replacement is a new order at the broker with its own client order
 * id; the old order ends as replaced once the broker accepts it, or stays as it was if it filled
 * first. Fields left {@code null} keep their current value.
 */
public record Replacement(String newClientOrderId, Integer quantity, BigDecimal limitPrice, TimeInForce timeInForce) {

    public Replacement {
        Objects.requireNonNull(newClientOrderId, "newClientOrderId");
        if (quantity != null && quantity <= 0) {
            throw new IllegalArgumentException("Replacement quantity must be positive");
        }
        if (quantity == null && limitPrice == null && timeInForce == null) {
            throw new IllegalArgumentException("A replacement must change something");
        }
    }
}
