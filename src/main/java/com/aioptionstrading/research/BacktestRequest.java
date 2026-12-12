package com.aioptionstrading.research;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * A provider-neutral research or backtest request. Everything that affects the result is here, so
 * the same request can be run again and compared.
 *
 * @param parameters strategy rules such as DTE, delta targets or entry time, as plain strings and
 *     kept in key order so the request has one canonical form
 * @param commissionPerContract assumed commission for each contract traded
 * @param slippagePerContract assumed slippage for each contract traded, in dollars
 * @param startingCapital capital the backtest starts with
 */
public record BacktestRequest(
        StrategyKind strategy,
        String underlying,
        LocalDate start,
        LocalDate end,
        Map<String, String> parameters,
        BigDecimal commissionPerContract,
        BigDecimal slippagePerContract,
        BigDecimal startingCapital) {

    public BacktestRequest {
        Objects.requireNonNull(strategy, "strategy");
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        Objects.requireNonNull(commissionPerContract, "commissionPerContract");
        Objects.requireNonNull(slippagePerContract, "slippagePerContract");
        Objects.requireNonNull(startingCapital, "startingCapital");
        if (underlying == null || !underlying.matches("[A-Z.^]{1,10}")) {
            throw new IllegalArgumentException("underlying must be an upper-case ticker");
        }
        if (end.isBefore(start)) {
            throw new IllegalArgumentException("end must not be before start");
        }
        if (commissionPerContract.signum() < 0 || slippagePerContract.signum() < 0) {
            throw new IllegalArgumentException("Costs must not be negative");
        }
        if (startingCapital.signum() <= 0) {
            throw new IllegalArgumentException("startingCapital must be positive");
        }
        commissionPerContract = commissionPerContract.stripTrailingZeros();
        slippagePerContract = slippagePerContract.stripTrailingZeros();
        startingCapital = startingCapital.stripTrailingZeros();
        parameters = parameters == null ? Map.of() : java.util.Collections.unmodifiableMap(new TreeMap<>(parameters));
    }
}
