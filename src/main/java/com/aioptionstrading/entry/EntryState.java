package com.aioptionstrading.entry;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Objects;

/**
 * What has been bought so far under a plan, from fills.
 *
 * @param units whole units held
 * @param costBasis total paid for them
 * @param maxLoss total worst-case loss of what is held
 * @param additionsMade how many planned additions have filled
 * @param lastEntryPrice unit price of the last entry
 * @param lastEntryAt time of the last entry
 * @param lastFillUnits units the last entry actually filled; the next addition is never larger
 */
public record EntryState(int units, BigDecimal costBasis, BigDecimal maxLoss, BigDecimal reservedCashUsed,
        int additionsMade, BigDecimal lastEntryPrice, Instant lastEntryAt, int lastFillUnits) {

    public EntryState {
        Objects.requireNonNull(costBasis, "costBasis");
        Objects.requireNonNull(maxLoss, "maxLoss");
        Objects.requireNonNull(reservedCashUsed, "reservedCashUsed");
        Objects.requireNonNull(lastEntryPrice, "lastEntryPrice");
        Objects.requireNonNull(lastEntryAt, "lastEntryAt");
        if (units <= 0 || additionsMade < 0 || lastFillUnits <= 0 || lastFillUnits > units) {
            throw new IllegalArgumentException("A started position holds at least one unit");
        }
    }

    /** After the initial entry fills. */
    public static EntryState initial(int units, EntryQuote quote, Instant at) {
        BigDecimal n = BigDecimal.valueOf(units);
        return new EntryState(units, quote.unitPrice().multiply(n), quote.maxLossPerUnit().multiply(n),
                BigDecimal.ZERO, 0, quote.unitPrice(), at, units);
    }

    /** After an addition fills. */
    public EntryState add(int added, EntryQuote quote, Instant at) {
        BigDecimal n = BigDecimal.valueOf(added);
        return new EntryState(units + added, costBasis.add(quote.unitPrice().multiply(n)),
                maxLoss.add(quote.maxLossPerUnit().multiply(n)), reservedCashUsed.add(quote.cashPerUnit().multiply(n)),
                additionsMade + 1, quote.unitPrice(), at, added);
    }

    public BigDecimal averageCost() {
        return costBasis.divide(BigDecimal.valueOf(units), 4, RoundingMode.HALF_EVEN);
    }
}
