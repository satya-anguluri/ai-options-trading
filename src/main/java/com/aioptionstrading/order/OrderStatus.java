package com.aioptionstrading.order;

import java.util.EnumSet;
import java.util.Set;

/**
 * Order lifecycle. {@link #UNKNOWN} means a submission's outcome is not known (for example a
 * timeout); it must be reconciled with the broker before anything is retried, so it can resolve
 * to any broker-reported state but never back to {@link #NEW}.
 */
public enum OrderStatus {
    NEW,
    SUBMITTED,
    PARTIALLY_FILLED,
    PENDING_CANCEL,
    UNKNOWN,
    FILLED,
    CANCELED,
    REJECTED,
    EXPIRED;

    public boolean isTerminal() {
        return this == FILLED || this == CANCELED || this == REJECTED || this == EXPIRED;
    }

    public boolean canTransitionTo(OrderStatus next) {
        return allowedNext().contains(next);
    }

    private Set<OrderStatus> allowedNext() {
        return switch (this) {
            case NEW -> EnumSet.of(SUBMITTED, UNKNOWN, REJECTED, CANCELED);
            case SUBMITTED -> EnumSet.of(PARTIALLY_FILLED, FILLED, PENDING_CANCEL, CANCELED, REJECTED, EXPIRED, UNKNOWN);
            case PARTIALLY_FILLED -> EnumSet.of(PARTIALLY_FILLED, FILLED, PENDING_CANCEL, CANCELED, EXPIRED, UNKNOWN);
            case PENDING_CANCEL -> EnumSet.of(PARTIALLY_FILLED, FILLED, CANCELED, EXPIRED, UNKNOWN);
            case UNKNOWN -> EnumSet.of(SUBMITTED, PARTIALLY_FILLED, FILLED, PENDING_CANCEL, CANCELED, REJECTED, EXPIRED);
            case FILLED, CANCELED, REJECTED, EXPIRED -> EnumSet.noneOf(OrderStatus.class);
        };
    }
}
