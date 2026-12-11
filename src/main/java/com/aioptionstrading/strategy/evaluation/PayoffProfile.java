package com.aioptionstrading.strategy.evaluation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Profit and loss of one strategy unit at its evaluation date (the first leg expiry).
 *
 * @param netDebit cash paid to open (negative means a net credit was received)
 * @param maxProfit largest gain, or {@code null} if unbounded
 * @param maxLoss largest loss as a positive number, or {@code null} if unbounded
 * @param breakEvens underlying prices where P&amp;L crosses zero, ascending
 * @param modeled true when some legs outlive the evaluation date and were valued with a model,
 *     so the profile is an estimate rather than exact
 */
public record PayoffProfile(
        LocalDate evaluationDate,
        BigDecimal netDebit,
        BigDecimal maxProfit,
        BigDecimal maxLoss,
        List<BigDecimal> breakEvens,
        boolean modeled) {

    public PayoffProfile {
        breakEvens = List.copyOf(breakEvens);
    }

    public boolean unboundedLoss() {
        return maxLoss == null;
    }

    public boolean unboundedProfit() {
        return maxProfit == null;
    }
}
