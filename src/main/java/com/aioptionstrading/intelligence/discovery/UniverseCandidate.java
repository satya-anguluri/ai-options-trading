package com.aioptionstrading.intelligence.discovery;

import com.aioptionstrading.marketdata.DataProvenance;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * One stock or ETF considered for the day's universe. Any metric may be {@code null} when the
 * provider did not give it; a missing metric earns no credit and is reported.
 *
 * @param shareVolume shares traded in the latest session
 * @param optionVolume option contracts traded in the latest session
 * @param openInterest total option open interest
 * @param medianSpreadPct median bid-ask spread of near-the-money options, as a fraction of mid
 * @param flowAlerts unusual-activity alerts in the lookback window
 */
public record UniverseCandidate(String ticker, Kind kind, Long shareVolume, Long optionVolume, Long openInterest,
        BigDecimal medianSpreadPct, Integer flowAlerts, DataProvenance provenance) {

    public enum Kind { STOCK, ETF }

    public UniverseCandidate {
        Objects.requireNonNull(ticker, "ticker");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(provenance, "provenance");
    }
}
