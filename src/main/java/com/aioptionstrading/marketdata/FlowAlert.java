package com.aioptionstrading.marketdata;

import com.aioptionstrading.market.OccSymbol;
import java.math.BigDecimal;

/**
 * An unusual options activity alert: a cluster of trades in one contract that matched a provider
 * rule. {@link #key()} identifies the alert for de-duplication.
 */
public record FlowAlert(
        String key,
        String ticker,
        OccSymbol contract,
        String rule,
        BigDecimal premium,
        BigDecimal askSidePremium,
        BigDecimal bidSidePremium,
        Long size,
        Long volume,
        Long openInterest,
        BigDecimal underlyingPrice,
        boolean sweep,
        DataProvenance provenance) {
}
