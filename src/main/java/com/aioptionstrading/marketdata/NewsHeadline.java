package com.aioptionstrading.marketdata;

import java.util.List;

/** A news headline and the tickers it mentions. */
public record NewsHeadline(
        String headline,
        String source,
        List<String> tickers,
        boolean major,
        String sentiment,
        DataProvenance provenance) {

    public NewsHeadline {
        tickers = tickers == null ? List.of() : List.copyOf(tickers);
    }
}
