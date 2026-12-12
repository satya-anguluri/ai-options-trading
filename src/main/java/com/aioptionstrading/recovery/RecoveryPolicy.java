package com.aioptionstrading.recovery;

import java.util.Objects;

/**
 * How to recover a position's outlay.
 *
 * @param minUnitsRetained whole units always kept, so the remaining position is explicit and measured
 * @param allowPartialProgress when selling everything allowed still would not recover the outlay,
 *     whether to sell it anyway (recording that recovery is not reached) or to sell nothing
 * @param targetDays days in which recovery is hoped for; reported only and never used to add risk
 */
public record RecoveryPolicy(String version, int minUnitsRetained, boolean allowPartialProgress, int targetDays) {

    public RecoveryPolicy {
        Objects.requireNonNull(version, "version");
        if (minUnitsRetained < 1) {
            throw new IllegalArgumentException("Capital recovery keeps at least one unit; selling all is an exit");
        }
        if (targetDays <= 0) {
            throw new IllegalArgumentException("targetDays must be positive");
        }
    }

    public static RecoveryPolicy defaults() {
        return new RecoveryPolicy("recovery-v1", 1, false, 90);
    }
}
