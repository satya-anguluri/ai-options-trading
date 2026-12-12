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

    /**
     * The underlying's price as of {@code at}, used to settle contracts at expiration. Implementations
     * must honour {@code at}: settlement asks for the price at the expiration close even when it runs
     * later, so later moves cannot change an expired contract's payoff.
     */
    Optional<BigDecimal> underlying(String root, Instant at);
}
