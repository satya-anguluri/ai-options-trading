package com.aioptionstrading.marketdata;

import com.aioptionstrading.market.OccSymbol;
import java.math.BigDecimal;

/**
 * One option contract's quote, activity and Greeks. Greeks and IV are nullable because providers
 * leave them out for contracts they cannot model. Charm and vanna are null unless the chain was
 * read with them. They come from a separate source, so {@code charmVannaProvenance} says where
 * and when they were calculated; {@code provenance} covers everything else.
 */
public record OptionContractSnapshot(
        OccSymbol symbol,
        BigDecimal bid,
        BigDecimal ask,
        BigDecimal last,
        BigDecimal impliedVolatility,
        BigDecimal delta,
        BigDecimal gamma,
        BigDecimal theta,
        BigDecimal vega,
        BigDecimal rho,
        BigDecimal charm,
        BigDecimal vanna,
        Long volume,
        Long openInterest,
        Long previousOpenInterest,
        BigDecimal totalPremium,
        DataProvenance provenance,
        DataProvenance charmVannaProvenance) {

    /** This contract with charm and vanna filled in from the given source. */
    public OptionContractSnapshot withCharmAndVanna(BigDecimal charm, BigDecimal vanna, DataProvenance source) {
        return new OptionContractSnapshot(symbol, bid, ask, last, impliedVolatility, delta, gamma, theta, vega,
                rho, charm, vanna, volume, openInterest, previousOpenInterest, totalPremium, provenance, source);
    }

    /** Midpoint of bid and ask, or null when either side is missing or the market is crossed. */
    public BigDecimal mid() {
        if (bid == null || ask == null || ask.compareTo(bid) < 0) {
            return null;
        }
        return bid.add(ask).divide(BigDecimal.valueOf(2));
    }
}
