package com.aioptionstrading.recovery;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A position bought for a debit, with every partial sale since. Money is in dollars with the
 * contract multiplier applied.
 *
 * @param initialUnits whole strategy units bought
 * @param initialOutlay total paid to open, including costs
 * @param maxLossPerUnit worst-case loss of one unit still held, or {@code null} when unbounded
 * @param closeValuePerUnit net that closing one unit would bring now, after costs
 */
public record RecoveringPosition(
        String positionId,
        LocalDate openedOn,
        int initialUnits,
        BigDecimal initialOutlay,
        BigDecimal maxLossPerUnit,
        BigDecimal closeValuePerUnit,
        List<Sale> sales) {

    public RecoveringPosition {
        Objects.requireNonNull(positionId, "positionId");
        Objects.requireNonNull(openedOn, "openedOn");
        Objects.requireNonNull(initialOutlay, "initialOutlay");
        Objects.requireNonNull(closeValuePerUnit, "closeValuePerUnit");
        sales = List.copyOf(sales == null ? List.of() : sales);
        if (initialUnits <= 0) {
            throw new IllegalArgumentException("A position starts with at least one unit");
        }
        if (initialOutlay.signum() <= 0) {
            throw new IllegalArgumentException("Capital recovery applies to positions opened for a debit");
        }
        if (sales.stream().mapToInt(Sale::completeUnits).sum() > initialUnits) {
            throw new IllegalArgumentException("Sales close more units than were bought");
        }
    }

    public int soldUnits() {
        return sales.stream().mapToInt(Sale::completeUnits).sum();
    }

    public int remainingUnits() {
        return initialUnits - soldUnits();
    }

    public BigDecimal realizedProceeds() {
        return sales.stream().map(Sale::netProceeds).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public RecoveryStatus status() {
        List<String> problems = new ArrayList<>();
        for (Sale s : sales) {
            if (s.unbalanced()) {
                problems.add("The sale at " + s.at() + " filled its legs out of proportion; only "
                        + s.completeUnits() + " whole units count and recovery is not claimed until the legs are"
                        + " balanced");
            }
        }
        BigDecimal proceeds = realizedProceeds();
        BigDecimal recovered = proceeds.max(BigDecimal.ZERO).min(initialOutlay);
        boolean full = problems.isEmpty() && proceeds.compareTo(initialOutlay) >= 0;
        int left = remainingUnits();
        BigDecimal n = BigDecimal.valueOf(left);
        return new RecoveryStatus(initialOutlay, proceeds, recovered, full, initialOutlay.subtract(proceeds), left,
                maxLossPerUnit == null ? null : maxLossPerUnit.multiply(n), closeValuePerUnit.multiply(n), problems);
    }

    /** This position with one more filled sale. */
    public RecoveringPosition sell(Sale sale) {
        List<Sale> more = new ArrayList<>(sales);
        more.add(sale);
        return new RecoveringPosition(positionId, openedOn, initialUnits, initialOutlay, maxLossPerUnit,
                closeValuePerUnit, more);
    }
}
