package com.aioptionstrading.research;

import java.math.BigDecimal;

/**
 * Normalized results. A field the provider did not report stays {@code null}; nothing is filled in
 * or estimated.
 */
public record BacktestMetrics(
        Integer trades,
        BigDecimal winRate,
        BigDecimal netProfit,
        BigDecimal maxDrawdown,
        BigDecimal cagr,
        BigDecimal sharpe) {

    public static BacktestMetrics none() {
        return new BacktestMetrics(null, null, null, null, null, null);
    }

    public boolean empty() {
        return trades == null && winRate == null && netProfit == null && maxDrawdown == null && cagr == null
                && sharpe == null;
    }
}
