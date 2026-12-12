package com.aioptionstrading.recovery;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * One closing order of part of a position, as filled.
 *
 * @param grossProceeds net premium received for everything that filled, before costs
 * @param costs commissions and fees paid for it
 * @param legs contracts filled per leg; units count only when every leg filled in proportion
 */
public record Sale(Instant at, BigDecimal grossProceeds, BigDecimal costs, List<LegFill> legs) {

    public Sale {
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(grossProceeds, "grossProceeds");
        Objects.requireNonNull(costs, "costs");
        legs = List.copyOf(legs);
        if (legs.isEmpty()) {
            throw new IllegalArgumentException("A sale fills at least one leg");
        }
        if (costs.signum() < 0) {
            throw new IllegalArgumentException("Costs must not be negative");
        }
    }

    /** Whole strategy units closed: the fewest any leg filled, by its ratio. */
    public int completeUnits() {
        return legs.stream().mapToInt(l -> l.filledContracts() / l.ratio()).min().orElse(0);
    }

    /** True when some leg filled more contracts than the complete units account for. */
    public boolean unbalanced() {
        int units = completeUnits();
        return legs.stream().anyMatch(l -> l.filledContracts() != units * l.ratio());
    }

    public BigDecimal netProceeds() {
        return grossProceeds.subtract(costs);
    }
}
