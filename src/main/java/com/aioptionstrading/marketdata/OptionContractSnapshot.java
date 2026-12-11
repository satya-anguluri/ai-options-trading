package com.aioptionstrading.marketdata;

import com.aioptionstrading.market.OccSymbol;
import java.math.BigDecimal;

/**
 * One option contract's quote, activity and Greeks. Greeks and IV are nullable because providers
 * leave them out for contracts they cannot model.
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
        Long volume,
        Long openInterest,
        Long previousOpenInterest,
        BigDecimal totalPremium,
        DataProvenance provenance) {

    /** Midpoint of bid and ask, or null when either side is missing or the market is crossed. */
    public BigDecimal mid() {
        if (bid == null || ask == null || ask.compareTo(bid) < 0) {
            return null;
        }
        return bid.add(ask).divide(BigDecimal.valueOf(2));
    }
}
