package com.aioptionstrading.paper;

import com.aioptionstrading.market.OccSymbol;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;

/**
 * A deterministic quote source for replays, demos and tests: the latest price set for each contract
 * is the price until it is changed. Underlying prices can also be given from a moment on, and a read
 * for an earlier moment sees the price that held then, so settling a contract late still uses the
 * price at expiration. It never calls a market data provider.
 */
public class FixtureQuoteSource implements QuoteSource {

    private final Map<String, PaperQuote> options = new HashMap<>();
    private final Map<String, NavigableMap<Instant, BigDecimal>> underlyings = new HashMap<>();

    public synchronized FixtureQuoteSource set(OccSymbol contract, String bid, String ask, Instant asOf) {
        options.put(contract.compact(), new PaperQuote(new BigDecimal(bid), new BigDecimal(ask), asOf));
        return this;
    }

    public synchronized FixtureQuoteSource remove(OccSymbol contract) {
        options.remove(contract.compact());
        return this;
    }

    /** Sets the underlying's price for every moment, replacing any history. */
    public synchronized FixtureQuoteSource underlying(String root, String price) {
        NavigableMap<Instant, BigDecimal> prices = new TreeMap<>();
        prices.put(Instant.MIN, new BigDecimal(price));
        underlyings.put(root, prices);
        return this;
    }

    /** Sets the underlying's price from {@code from} on; earlier moments keep their prices. */
    public synchronized FixtureQuoteSource underlying(String root, String price, Instant from) {
        underlyings.computeIfAbsent(root, r -> new TreeMap<>()).put(from, new BigDecimal(price));
        return this;
    }

    @Override
    public synchronized Optional<PaperQuote> option(OccSymbol contract, Instant at) {
        return Optional.ofNullable(options.get(contract.compact()));
    }

    @Override
    public synchronized Optional<BigDecimal> underlying(String root, Instant at) {
        NavigableMap<Instant, BigDecimal> prices = underlyings.get(root);
        if (prices == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(prices.floorEntry(at)).map(Map.Entry::getValue);
    }
}
