package com.aioptionstrading.paper;

import com.aioptionstrading.market.OccSymbol;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

/**
 * Where paper trading reads prices. The simulated broker fills against it and the engine sizes and
 * exits against it, so both see the same market.
 */
public interface QuoteSource {

    Optional<PaperQuote> option(OccSymbol contract, Instant at);

    /** The underlying's last price, used to settle contracts at expiration. */
    Optional<BigDecimal> underlying(String root, Instant at);
}
