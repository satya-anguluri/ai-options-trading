package com.aioptionstrading.paper;

import com.aioptionstrading.market.OccSymbol;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * A deterministic quote source for replays, demos and tests: the latest price set for each contract
 * is the price until it is changed. It never calls a market data provider.
 */
public class FixtureQuoteSource implements QuoteSource {

    private final Map<String, PaperQuote> options = new HashMap<>();
    private final Map<String, BigDecimal> underlyings = new HashMap<>();

    public synchronized FixtureQuoteSource set(OccSymbol contract, String bid, String ask, Instant asOf) {
        options.put(contract.compact(), new PaperQuote(new BigDecimal(bid), new BigDecimal(ask), asOf));
        return this;
    }

    public synchronized FixtureQuoteSource remove(OccSymbol contract) {
        options.remove(contract.compact());
        return this;
    }

    public synchronized FixtureQuoteSource underlying(String root, String price) {
        underlyings.put(root, new BigDecimal(price));
        return this;
    }

    @Override
    public synchronized Optional<PaperQuote> option(OccSymbol contract, Instant at) {
        return Optional.ofNullable(options.get(contract.compact()));
    }

    @Override
    public synchronized Optional<BigDecimal> underlying(String root, Instant at) {
        return Optional.ofNullable(underlyings.get(root));
    }
}
