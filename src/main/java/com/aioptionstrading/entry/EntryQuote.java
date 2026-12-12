package com.aioptionstrading.entry;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Current per-unit numbers for buying more of the strategy, from a fresh evaluation.
 *
 * @param unitPrice net price of one unit at executable prices, which is also the cost basis it adds
 * @param maxLossPerUnit worst-case loss of one unit bought now, including costs
 * @param cashPerUnit cash or collateral one unit needs
 * @param stressLossPerUnit loss of one unit in the worst stress scenario
 */
public record EntryQuote(
        BigDecimal unitPrice,
        BigDecimal maxLossPerUnit,
        BigDecimal cashPerUnit,
        BigDecimal deltaPerUnit,
        BigDecimal vegaPerUnit,
        BigDecimal stressLossPerUnit,
        boolean liquidityAcceptable,
        boolean executionEligible,
        LocalDate expiration,
        Instant quotedAt) {

    public EntryQuote {
        Objects.requireNonNull(unitPrice, "unitPrice");
        Objects.requireNonNull(cashPerUnit, "cashPerUnit");
        Objects.requireNonNull(deltaPerUnit, "deltaPerUnit");
        Objects.requireNonNull(vegaPerUnit, "vegaPerUnit");
        Objects.requireNonNull(stressLossPerUnit, "stressLossPerUnit");
        Objects.requireNonNull(expiration, "expiration");
        Objects.requireNonNull(quotedAt, "quotedAt");
    }
}
