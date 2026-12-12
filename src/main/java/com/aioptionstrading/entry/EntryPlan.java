package com.aioptionstrading.entry;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Everything decided before the first contract is bought, and never loosened afterwards.
 *
 * @param positionId stable id of the position the plan builds
 * @param strategyVersion the strategy and its version that proposed the trade
 * @param positionBudget most the whole position may lose at worst, across every unit it may hold
 * @param reservedCash cash set aside for additions; additions never spend more than this
 * @param initialUnits whole units bought at the start
 * @param additions whole units of each allowed addition, in order; none may be larger than the one
 *     before or than the initial entry, so size never grows as a trade goes against it
 * @param allowed which kinds of addition the plan permits
 * @param minDaysToExpiry no addition with fewer days than this to expiration
 * @param minTimeBetweenEntries no addition sooner than this after the last entry
 * @param stepUp a price this share above the last entry counts as averaging up
 * @param stepDown a price this share below the last entry counts as averaging down
 * @param maxAverageDownLoss averaging down is refused once the position has lost this share of what it cost
 * @param invalidations conditions that end the thesis and close the position
 */
public record EntryPlan(
        String positionId,
        String underlying,
        String sector,
        String correlationGroup,
        String strategyVersion,
        BigDecimal positionBudget,
        BigDecimal reservedCash,
        int initialUnits,
        List<Integer> additions,
        List<AdditionKind> allowed,
        int minDaysToExpiry,
        Duration minTimeBetweenEntries,
        BigDecimal stepUp,
        BigDecimal stepDown,
        BigDecimal maxAverageDownLoss,
        List<Invalidation> invalidations,
        Instant createdAt) {

    public EntryPlan {
        Objects.requireNonNull(positionId, "positionId");
        Objects.requireNonNull(underlying, "underlying");
        Objects.requireNonNull(strategyVersion, "strategyVersion");
        Objects.requireNonNull(positionBudget, "positionBudget");
        Objects.requireNonNull(reservedCash, "reservedCash");
        Objects.requireNonNull(minTimeBetweenEntries, "minTimeBetweenEntries");
        Objects.requireNonNull(stepUp, "stepUp");
        Objects.requireNonNull(stepDown, "stepDown");
        Objects.requireNonNull(maxAverageDownLoss, "maxAverageDownLoss");
        Objects.requireNonNull(createdAt, "createdAt");
        additions = List.copyOf(additions == null ? List.of() : additions);
        allowed = List.copyOf(allowed == null ? List.of() : allowed);
        invalidations = List.copyOf(invalidations == null ? List.of() : invalidations);
        if (positionBudget.signum() <= 0) {
            throw new IllegalArgumentException("The position budget must be positive");
        }
        if (reservedCash.signum() < 0) {
            throw new IllegalArgumentException("Reserved cash must not be negative");
        }
        if (initialUnits <= 0) {
            throw new IllegalArgumentException("The initial entry must be at least one whole unit");
        }
        int previous = initialUnits;
        for (int units : additions) {
            if (units <= 0) {
                throw new IllegalArgumentException("Each addition must be at least one whole unit");
            }
            if (units > previous) {
                throw new IllegalArgumentException("Addition of " + units + " units is larger than the " + previous
                        + " before it: sizes may not grow (no Martingale sizing)");
            }
            previous = units;
        }
        if (!additions.isEmpty() && allowed.isEmpty()) {
            throw new IllegalArgumentException("A plan with additions must say which kinds are allowed");
        }
        if (invalidations.isEmpty()) {
            throw new IllegalArgumentException("A plan needs at least one invalidation condition");
        }
        if (minDaysToExpiry < 0 || minTimeBetweenEntries.isNegative()) {
            throw new IllegalArgumentException("Minimum days and time between entries must not be negative");
        }
        if (stepUp.signum() <= 0 || stepDown.signum() <= 0) {
            throw new IllegalArgumentException("Price steps must be positive");
        }
        if (maxAverageDownLoss.signum() <= 0 || maxAverageDownLoss.compareTo(BigDecimal.ONE) >= 0) {
            throw new IllegalArgumentException("maxAverageDownLoss must be above 0 and below 1");
        }
    }

    /** Most units the plan can ever hold. */
    public int maxUnits() {
        return initialUnits + additions.stream().mapToInt(Integer::intValue).sum();
    }
}
