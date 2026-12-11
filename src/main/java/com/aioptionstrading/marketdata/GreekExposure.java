package com.aioptionstrading.marketdata;

import java.math.BigDecimal;

/**
 * Market makers' dollar exposure to one Greek at one strike, per 1% move in the underlying, split
 * by calls and puts and by how it was estimated. Positive is long and negative is short. Any part
 * may be null when the provider left it out.
 *
 * @param callOpenInterest exposure of call open interest
 * @param putOpenInterest  exposure of put open interest
 * @param callVolume       exposure of today's call volume
 * @param putVolume        exposure of today's put volume
 * @param callAsk          call volume traded near the ask (market makers short)
 * @param callBid          call volume traded near the bid (market makers long)
 * @param putAsk           put volume traded near the ask
 * @param putBid           put volume traded near the bid
 */
public record GreekExposure(
        BigDecimal callOpenInterest,
        BigDecimal putOpenInterest,
        BigDecimal callVolume,
        BigDecimal putVolume,
        BigDecimal callAsk,
        BigDecimal callBid,
        BigDecimal putAsk,
        BigDecimal putBid) {

    /** Calls plus puts by open interest, or null when either side is missing. */
    public BigDecimal byOpenInterest() {
        return sum(callOpenInterest, putOpenInterest);
    }

    /** Calls plus puts by volume, or null when either side is missing. */
    public BigDecimal byVolume() {
        return sum(callVolume, putVolume);
    }

    /** Ask and bid exposure of calls and puts together, or null when any part is missing. */
    public BigDecimal directional() {
        return sum(callAsk, callBid, putAsk, putBid);
    }

    private static BigDecimal sum(BigDecimal... parts) {
        BigDecimal total = BigDecimal.ZERO;
        for (BigDecimal part : parts) {
            if (part == null) {
                return null;
            }
            total = total.add(part);
        }
        return total;
    }
}
