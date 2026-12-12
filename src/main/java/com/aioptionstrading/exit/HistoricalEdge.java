package com.aioptionstrading.exit;

import com.aioptionstrading.decision.EvidenceType;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * Recorded evidence on what holding on from this stage has returned: the average further return on
 * risk of similar positions kept open, how many trades it rests on, and whether it is backtest,
 * paper or live evidence.
 */
public record HistoricalEdge(BigDecimal holdReturn, int sampleSize, EvidenceType source) {
    public HistoricalEdge {
        Objects.requireNonNull(holdReturn, "holdReturn");
        Objects.requireNonNull(source, "source");
        if (sampleSize < 0) {
            throw new IllegalArgumentException("sampleSize must not be negative");
        }
    }
}
