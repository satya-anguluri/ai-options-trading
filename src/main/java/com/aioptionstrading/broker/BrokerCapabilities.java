package com.aioptionstrading.broker;

import java.util.List;
import java.util.Objects;

/**
 * What a broker integration supports, checked from the broker's documentation rather than
 * assumed. Orders that fall outside it are refused before they are sent.
 *
 * @param maxLegs              the most legs one order may have
 * @param multiLegReplace      whether an open multi-leg order can be replaced in place
 * @param reportsSettledCash   whether the account balance includes settled cash
 * @param unsupported          operations this integration does not offer, in plain words, for
 *                             the docs and the health page
 */
public record BrokerCapabilities(
        String broker,
        boolean paper,
        int maxLegs,
        boolean multiLegReplace,
        boolean reportsSettledCash,
        int requestsPerMinute,
        List<String> unsupported) {

    public BrokerCapabilities {
        Objects.requireNonNull(broker, "broker");
        unsupported = List.copyOf(unsupported);
    }
}
