package com.aioptionstrading.marketdata.unusualwhales;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Calls each endpoint the platform uses once and records whether the subscribed plan includes it.
 * Used by the opt-in live smoke test to document real entitlements instead of assuming them. Each
 * probe spends one request from the monthly budget.
 */
public class EntitlementProbe {

    /** What one endpoint returned. */
    public enum Coverage { AVAILABLE, NOT_IN_PLAN, FAILED }

    /** One probed endpoint. {@code detail} is the error message for a failure, never a credential. */
    public record Result(String endpoint, Coverage coverage, String detail) {
    }

    private final UnusualWhalesClient client;

    public EntitlementProbe(UnusualWhalesClient client) {
        this.client = client;
    }

    /** Probes the endpoints for one liquid ticker, such as SPY. */
    public List<Result> probe(String ticker) {
        String t = UnusualWhalesClient.ticker(ticker);
        Map<String, Map<String, ?>> endpoints = new LinkedHashMap<>();
        endpoints.put("/api/stock/" + t + "/stock-state", Map.of());
        endpoints.put("/api/stock/" + t + "/option-contracts", Map.of("limit", 1));
        endpoints.put("/api/stock/" + t + "/interpolated-iv", Map.of());
        endpoints.put("/api/option-trades/flow-alerts", Map.of("ticker_symbol", t, "limit", 1));
        endpoints.put("/api/market/market-tide", Map.of());
        endpoints.put("/api/news/headlines", Map.of("limit", 1));
        endpoints.put("/api/earnings/" + t, Map.of());
        endpoints.put("/api/market/economic-calendar", Map.of());
        endpoints.put("/api/stock/" + t + "/spot-exposures/strike", Map.of());
        endpoints.put("/api/stock/" + t + "/financials", Map.of());
        return endpoints.entrySet().stream().map(e -> probeOne(e.getKey(), e.getValue())).toList();
    }

    private Result probeOne(String path, Map<String, ?> query) {
        try {
            client.get(path, query);
            return new Result(path, Coverage.AVAILABLE, null);
        } catch (UnusualWhalesException.NotEntitled e) {
            return new Result(path, Coverage.NOT_IN_PLAN, e.getMessage());
        } catch (UnusualWhalesException e) {
            return new Result(path, Coverage.FAILED, e.getMessage());
        }
    }
}
