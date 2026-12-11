package com.aioptionstrading.risk;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Risk of one open position (or pending order, which counts as if filled): worst-case loss,
 * Greeks in portfolio units, and the loss in the worst stress scenario.
 */
public record Exposure(String underlying, String sector, String correlationGroup, BigDecimal maxLoss,
        BigDecimal delta, BigDecimal vega, BigDecimal stressLoss) {

    public Exposure {
        Objects.requireNonNull(underlying, "underlying");
        Objects.requireNonNull(maxLoss, "maxLoss");
        Objects.requireNonNull(delta, "delta");
        Objects.requireNonNull(vega, "vega");
        Objects.requireNonNull(stressLoss, "stressLoss");
    }
}
