package com.aioptionstrading.broker;

import java.util.List;

/** An order was refused before it reached the broker. */
public class OrderNotEligibleException extends RuntimeException {

    private final List<String> reasons;

    public OrderNotEligibleException(List<String> reasons) {
        super("Order not sent: " + String.join("; ", reasons));
        this.reasons = List.copyOf(reasons);
    }

    public List<String> reasons() {
        return reasons;
    }
}
