package com.aioptionstrading.research;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * What a provider was found to offer when it was last checked.
 *
 * @param tools tool names the provider listed
 * @param strategies strategy families confirmed as supported
 * @param datasets data sets the provider says it uses, when it says
 * @param coverageStart earliest date results can cover, or {@code null} if unknown
 * @param coverageEnd latest date results can cover, or {@code null} if unknown
 * @param problems reasons the provider cannot be used, empty when it can
 */
public record ResearchCapabilities(
        String provider,
        Instant verifiedAt,
        List<String> tools,
        Set<StrategyKind> strategies,
        List<String> datasets,
        LocalDate coverageStart,
        LocalDate coverageEnd,
        List<String> problems) {

    public ResearchCapabilities {
        tools = List.copyOf(tools);
        strategies = Set.copyOf(strategies);
        datasets = List.copyOf(datasets);
        problems = List.copyOf(problems);
    }

    public boolean usable() {
        return problems.isEmpty();
    }

    /** Why this request cannot run here, or {@code null} when it can. */
    public String unsupportedReason(BacktestRequest request) {
        if (!usable()) {
            return provider + " is not usable: " + String.join("; ", problems);
        }
        if (!strategies.contains(request.strategy())) {
            return provider + " has no verified support for " + request.strategy();
        }
        if (coverageStart != null && request.start().isBefore(coverageStart)) {
            return provider + " data starts " + coverageStart + ", after the requested start " + request.start();
        }
        if (coverageEnd != null && request.end().isAfter(coverageEnd)) {
            return provider + " data ends " + coverageEnd + ", before the requested end " + request.end();
        }
        return null;
    }

    public static ResearchCapabilities unavailable(String provider, Instant at, String problem) {
        return new ResearchCapabilities(provider, at, List.of(), Set.of(), List.of(), null, null, List.of(problem));
    }
}
