package com.aioptionstrading.paper;

import com.aioptionstrading.market.OccSymbol;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One open long option position as the exit advisor sees it.
 *
 * @param quote   the current quote, or null when there is none
 * @param reduced true once part of the position has been sold, so a partial exit is not repeated
 */
public record PaperHolding(OccSymbol contract, long quantity, BigDecimal avgPrice, PaperQuote quote, boolean reduced,
        LocalDate today) {
}
