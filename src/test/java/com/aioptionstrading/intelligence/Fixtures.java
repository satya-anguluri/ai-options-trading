package com.aioptionstrading.intelligence;

import com.aioptionstrading.marketdata.DataProvenance;
import java.time.Instant;

final class Fixtures {

    static final Instant NOW = Instant.parse("2026-12-11T13:30:00Z");

    private Fixtures() {
    }

    static DataProvenance at(Instant asOf) {
        return new DataProvenance("unusual_whales", "/test", asOf, asOf == null ? NOW : asOf);
    }

    static EvidenceItem item(String id, EvidenceItem.Category category, String ticker, Instant asOf) {
        return new EvidenceItem(id, category, ticker, category + " for " + ticker, at(asOf));
    }
}
