package com.aioptionstrading.arena;

import com.aioptionstrading.decision.EvidenceType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * The arena's results. Every figure here is simulated ({@link EvidenceType#BACKTEST}) and must be
 * kept apart from paper and live results.
 *
 * @param labels what the reader must know before trusting any number, such as synthetic data
 * @param providerGaps what could not be tested, and why
 */
public record ArenaReport(String runKey, String engineVersion, EvidenceType evidence, String datasetId,
        String datasetVersion, String datasetFingerprint, LocalDate from, LocalDate to, Instant createdAt,
        ArenaConfig config, List<String> labels, List<String> providerGaps, List<Contestant> contestants) {

    public ArenaReport {
        labels = List.copyOf(labels);
        providerGaps = List.copyOf(providerGaps);
        contestants = List.copyOf(contestants);
    }

    public record Contestant(ArenaPortfolio portfolio, boolean supported, String unsupportedReason,
            List<ScenarioResult> scenarios) {
        public Contestant {
            scenarios = List.copyOf(scenarios);
        }
    }

    /**
     * @param wholePeriod every entry and exit style over the whole history: in-sample, for comparison
     *     only, never for promotion
     * @param windows the style chosen on each training window and the test dates it was used on
     * @param outOfSample the walk-forward result, or {@code null} when the history is too short
     */
    public record ScenarioResult(Simulator.Scenario scenario, List<ComboResult> wholePeriod, List<Window> windows,
            Metrics outOfSample, List<Trade> outOfSampleTrades, PromotionCriteria.Decision promotion) {
        public ScenarioResult {
            wholePeriod = List.copyOf(wholePeriod);
            windows = List.copyOf(windows);
            outOfSampleTrades = List.copyOf(outOfSampleTrades);
        }
    }

    public record ComboResult(EntryStyle entry, ExitStyle exit, Metrics metrics) {
    }

    /** @param chosen {@code null} when no style made enough training trades, so the test window is skipped */
    public record Window(LocalDate trainFrom, LocalDate trainTo, LocalDate testFrom, LocalDate testTo,
            Simulator.Combo chosen, Double trainExpectancyAfterCosts) {
    }
}
