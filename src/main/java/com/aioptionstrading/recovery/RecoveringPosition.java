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
 * @param legs every leg the position opened with; fills are checked against these, so a leg that
 *     did not fill counts as zero rather than being left out
 */
public record RecoveringPosition(
        String positionId,
        LocalDate openedOn,
        int initialUnits,
        BigDecimal initialOutlay,
        BigDecimal maxLossPerUnit,
        BigDecimal closeValuePerUnit,
        List<PositionLeg> legs,
        List<Sale> sales) {

    public RecoveringPosition {
        Objects.requireNonNull(positionId, "positionId");
        Objects.requireNonNull(openedOn, "openedOn");
        Objects.requireNonNull(initialOutlay, "initialOutlay");
        Objects.requireNonNull(closeValuePerUnit, "closeValuePerUnit");
        legs = List.copyOf(Objects.requireNonNull(legs, "legs"));
        sales = List.copyOf(sales == null ? List.of() : sales);
        if (legs.isEmpty()) {
            throw new IllegalArgumentException("A position has at least one leg");
        }
        if (legs.stream().map(PositionLeg::contract).distinct().count() != legs.size()) {
            throw new IllegalArgumentException("Each contract appears in one leg");
        }
        for (Sale s : sales) {
            for (LegFill f : s.legs()) {
                PositionLeg leg = legs.stream().filter(l -> l.contract().equals(f.contract())).findFirst()
                        .orElseThrow(() -> new IllegalArgumentException(f.contract() + " is not a leg of this position"));
                if (leg.ratio() != f.ratio()) {
                    throw new IllegalArgumentException("A fill of " + f.contract() + " gives ratio " + f.ratio()
                            + " but the leg has " + leg.ratio());
                }
            }
        }
        if (initialUnits <= 0) {
            throw new IllegalArgumentException("A position starts with at least one unit");
        }
        if (initialOutlay.signum() <= 0) {
            throw new IllegalArgumentException("Capital recovery applies to positions opened for a debit");
        }
        for (PositionLeg leg : legs) {
            if (filled(sales, leg) > (long) initialUnits * leg.ratio()) {
                throw new IllegalArgumentException("Sales close more units than were bought");
            }
        }
    }

    private static long filled(List<Sale> sales, PositionLeg leg) {
        return sales.stream().flatMap(s -> s.legs().stream()).filter(f -> f.contract().equals(leg.contract()))
                .mapToLong(LegFill::filledContracts).sum();
    }

    /** Whole units closed across every sale so far: the fewest any leg has filled, by its ratio. */
    public int soldUnits() {
        return (int) legs.stream().mapToLong(l -> filled(sales, l) / l.ratio()).min().orElse(0);
    }

    /** True when, counting every sale so far, some leg has closed more than the whole units account for. */
    public boolean unbalanced() {
        long units = soldUnits();
        return legs.stream().anyMatch(l -> filled(sales, l) != units * l.ratio());
    }

    public int remainingUnits() {
        return initialUnits - soldUnits();
    }

    public BigDecimal realizedProceeds() {
        return sales.stream().map(Sale::netProceeds).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public RecoveryStatus status() {
        List<String> problems = new ArrayList<>();
        boolean unbalanced = unbalanced();
        if (unbalanced) {
            problems.add("Closing orders so far filled the legs out of proportion; only " + soldUnits()
                    + " whole units count, what is still held is no longer whole spreads, and recovery is not"
                    + " claimed until the legs are balanced");
        }
        BigDecimal proceeds = realizedProceeds();
        BigDecimal recovered = proceeds.max(BigDecimal.ZERO).min(initialOutlay);
        boolean full = problems.isEmpty() && proceeds.compareTo(initialOutlay) >= 0;
        int left = remainingUnits();
        BigDecimal n = BigDecimal.valueOf(left);
        // Per-unit loss and value describe whole units; uneven legs (say an uncovered short) are unknown.
        BigDecimal residualLoss = unbalanced || maxLossPerUnit == null ? null : maxLossPerUnit.multiply(n);
        BigDecimal residualValue = unbalanced ? null : closeValuePerUnit.multiply(n);
        return new RecoveryStatus(initialOutlay, proceeds, recovered, full, initialOutlay.subtract(proceeds), left,
                residualLoss, residualValue, problems);
    }

    /** This position with one more filled sale. */
    public RecoveringPosition sell(Sale sale) {
        List<Sale> more = new ArrayList<>(sales);
        more.add(sale);
        return new RecoveringPosition(positionId, openedOn, initialUnits, initialOutlay, maxLossPerUnit,
                closeValuePerUnit, legs, more);
    }
}
