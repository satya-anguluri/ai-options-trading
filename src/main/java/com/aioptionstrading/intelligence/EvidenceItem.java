package com.aioptionstrading.intelligence;

import com.aioptionstrading.marketdata.DataProvenance;
import java.util.Objects;

/**
 * One piece of point-in-time evidence in a snapshot. Research must cite these by {@link #id()}, so
 * every claim can be traced to what was actually known when the report was made.
 *
 * @param ticker the symbol it is about, or {@code null} for market-wide evidence
 * @param summary a short, plain statement of the value, written by this platform, not the provider
 */
public record EvidenceItem(String id, Category category, String ticker, String summary, DataProvenance provenance) {

    public enum Category { QUOTE, IV, FLOW, NEWS, EARNINGS, ECONOMIC_EVENT, MARKET_TIDE, TECHNICAL, HISTORY }

    public EvidenceItem {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(summary, "summary");
        Objects.requireNonNull(provenance, "provenance");
    }
}
