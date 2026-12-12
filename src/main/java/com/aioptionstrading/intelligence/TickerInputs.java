package com.aioptionstrading.intelligence;

import com.aioptionstrading.strategy.evaluation.MarketRegime;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * The deterministic read for one ticker, worked out from the same data as the snapshot.
 *
 * @param regime direction and volatility; direction comes from flow positioning and is context only
 * @param regimeEvidence how the regime was read, in plain words
 * @param lastPrice the latest price, or {@code null} when unknown
 */
public record TickerInputs(String ticker, MarketRegime regime, List<String> regimeEvidence, BigDecimal lastPrice) {

    public TickerInputs {
        Objects.requireNonNull(ticker, "ticker");
        Objects.requireNonNull(regime, "regime");
        regimeEvidence = List.copyOf(regimeEvidence);
    }
}
