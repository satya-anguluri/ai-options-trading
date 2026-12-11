package com.aioptionstrading.marketdata;

import java.time.Instant;

/** A scheduled economic report, FOMC meeting or Fed speaker. Values are kept as the provider's text. */
public record EconomicEvent(
        String name,
        String type,
        Instant startsAt,
        String period,
        String forecast,
        String previous,
        DataProvenance provenance) {
}
