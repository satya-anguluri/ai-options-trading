package com.aioptionstrading.intelligence;

import com.aioptionstrading.intelligence.research.GroundedResearch;
import java.math.BigDecimal;

/**
 * How one pre-market brief compared with the close. Recorded whatever the result, so misses are
 * kept as carefully as hits.
 *
 * @param movePct close against the plan's price, as a fraction
 */
public record PlanReview(String ticker, GroundedResearch.Stance plannedStance, BigDecimal planPrice,
        BigDecimal closePrice, BigDecimal movePct, Outcome outcome) {

    public enum Outcome { AGREED, DISAGREED, NO_STANCE, UNKNOWN }
}
