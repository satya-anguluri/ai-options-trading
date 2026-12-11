package com.aioptionstrading.risk;

import java.time.Instant;
import java.util.List;

/**
 * The guardian's answer. {@code RESIZED} approves fewer units than asked; {@code REJECTED}
 * approves none. {@code reasons} names every limit that cut or blocked the trade.
 */
public record RiskVerdict(Status status, int requestedQuantity, int approvedQuantity, List<String> reasons,
        String policyVersion, KillSwitchState killSwitch, Instant evaluatedAt) {

    public enum Status { APPROVED, RESIZED, REJECTED }

    public RiskVerdict {
        reasons = List.copyOf(reasons);
    }

    public boolean approved() {
        return status != Status.REJECTED;
    }
}
