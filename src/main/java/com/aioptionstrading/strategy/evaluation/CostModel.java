package com.aioptionstrading.strategy.evaluation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;

/**
 * Round-trip trading costs for one strategy unit: commission per option contract on entry and on
 * exit, plus slippage modeled as a fraction of each leg's bid-ask spread on entry and on exit
 * (entry prices are assumed at the mid). Stock legs are assumed commission-free with no slippage.
 */
public record CostModel(BigDecimal commissionPerContract, BigDecimal spreadFractionPerSide) {

    public CostModel {
        Objects.requireNonNull(commissionPerContract, "commissionPerContract");
        Objects.requireNonNull(spreadFractionPerSide, "spreadFractionPerSide");
        if (commissionPerContract.signum() < 0 || spreadFractionPerSide.signum() < 0) {
            throw new IllegalArgumentException("Costs cannot be negative");
        }
    }

    public static CostModel defaults() {
        return new CostModel(new BigDecimal("0.65"), new BigDecimal("0.50"));
    }

    /** Commissions and slippage to open one unit: half of {@link #roundTripCost}. */
    public BigDecimal entryCost(List<Leg> legs) {
        return roundTripCost(legs).divide(BigDecimal.valueOf(2), 4, RoundingMode.HALF_EVEN);
    }

    public BigDecimal roundTripCost(List<Leg> legs) {
        BigDecimal total = BigDecimal.ZERO;
        for (Leg leg : legs) {
            if (leg.isStock()) {
                continue;
            }
            BigDecimal contracts = BigDecimal.valueOf(leg.ratio());
            BigDecimal commission = commissionPerContract.multiply(contracts);
            BigDecimal slippage = leg.option().spread().multiply(spreadFractionPerSide).multiply(contracts)
                    .multiply(BigDecimal.valueOf(leg.option().multiplier()));
            total = total.add(commission.add(slippage).multiply(BigDecimal.valueOf(2)));
        }
        return total.setScale(4, RoundingMode.HALF_EVEN);
    }
}
