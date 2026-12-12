package com.aioptionstrading.exit;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * The simple rule the adaptive engine is compared against: close everything once the gain per unit
 * reaches a fixed dollar target, or the loss reaches a fixed dollar stop.
 */
public record FixedTargetExit(BigDecimal targetGain, BigDecimal stopLoss) {

    public FixedTargetExit {
        Objects.requireNonNull(targetGain, "targetGain");
        Objects.requireNonNull(stopLoss, "stopLoss");
        if (targetGain.signum() <= 0 || stopLoss.signum() <= 0) {
            throw new IllegalArgumentException("Target and stop must be positive");
        }
    }

    public boolean exits(BigDecimal gainPerUnit) {
        return gainPerUnit.compareTo(targetGain) >= 0 || gainPerUnit.compareTo(stopLoss.negate()) <= 0;
    }
}
