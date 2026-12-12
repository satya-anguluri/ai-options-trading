package com.aioptionstrading.governance;

import java.util.List;
import java.util.Objects;

/**
 * What governance said.
 *
 * @param reference the governance system's own id for the review, when it gave one
 */
public record GovernanceVerdict(Status status, String gateway, String reference, List<String> reasons) {

    public enum Status { APPROVED, REJECTED, UNAVAILABLE }

    public GovernanceVerdict {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(gateway, "gateway");
        reasons = List.copyOf(reasons);
    }

    public boolean approved() {
        return status == Status.APPROVED;
    }
}
