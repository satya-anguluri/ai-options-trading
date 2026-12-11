package com.aioptionstrading.marketdata;

import com.aioptionstrading.market.OccSymbol;
import java.math.BigDecimal;

/**
 * One reported option trade, with the quote and Greeks at the moment it printed.
 *
 * @param id              the provider's trade id, for de-duplication
 * @param premium         price times size times the contract multiplier
 * @param side            which side of the quote the trade printed on, as the provider tags it
 * @param openInterest    open interest as of the prior close
 * @param volume          the contract's session volume including this trade
 * @param underlyingPrice the underlying's price at the trade, or null where the provider leaves it
 *                        out (index underlyings)
 */
public record OptionTrade(
        String id,
        String underlying,
        OccSymbol contract,
        BigDecimal price,
        Long size,
        BigDecimal premium,
        Side side,
        BigDecimal bid,
        BigDecimal ask,
        BigDecimal underlyingPrice,
        BigDecimal impliedVolatility,
        BigDecimal delta,
        Long openInterest,
        Long volume,
        String exchange,
        DataProvenance provenance) {

    /** Where the trade printed against the quote; {@code UNKNOWN} when the provider gave no side. */
    public enum Side {
        ASK, BID, MID, NO_SIDE, UNKNOWN
    }
}
