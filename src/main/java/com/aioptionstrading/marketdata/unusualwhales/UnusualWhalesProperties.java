package com.aioptionstrading.marketdata.unusualwhales;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings for the Unusual Whales market data API.
 *
 * <p>The integration is off unless {@code integrations.unusual-whales.enabled} is true. The token
 * comes only from the {@code UW_API_TOKEN} environment variable (or a secret mapped to it) and is
 * never logged: {@link #toString()} and every error message leave it out.
 *
 * @param monthlyRequestBudget the most REST requests to send per calendar month (New York time),
 *                             matching the subscribed plan; {@code null} means no local cap
 * @param maxConcurrentRequests the provider allows a limited number of requests in flight at once
 */
@ConfigurationProperties("integrations.unusual-whales")
public record UnusualWhalesProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("https://api.unusualwhales.com") URI baseUrl,
        @DefaultValue("wss://api.unusualwhales.com/socket") URI socketUrl,
        String token,
        @DefaultValue("100001") String clientApiId,
        @DefaultValue("ai-options-trading/0.1") String userAgent,
        Integer monthlyRequestBudget,
        @DefaultValue("3") int maxConcurrentRequests,
        @DefaultValue("3") int maxRetries,
        @DefaultValue("500ms") Duration initialBackoff,
        @DefaultValue("10s") Duration maxBackoff,
        @DefaultValue("15s") Duration requestTimeout,
        @DefaultValue Stream stream) {

    public UnusualWhalesProperties {
        if (maxConcurrentRequests < 1) {
            throw new IllegalArgumentException("maxConcurrentRequests must be at least 1");
        }
        if (maxRetries < 0) {
            throw new IllegalArgumentException("maxRetries cannot be negative");
        }
        if (monthlyRequestBudget != null && monthlyRequestBudget < 1) {
            throw new IllegalArgumentException("monthlyRequestBudget must be positive when set");
        }
        stream = stream == null ? new Stream(false, Duration.ofSeconds(1), Duration.ofSeconds(60), 10_000) : stream;
    }

    public boolean hasToken() {
        return token != null && !token.isBlank();
    }

    /**
     * Streaming settings. The provider sends no missed messages after a disconnect, so the stream
     * reports each gap for callers to backfill over REST.
     *
     * @param enabled      connect the stream on startup; needs a plan that includes websockets
     * @param dedupeWindow how many recent message ids to remember for de-duplication
     */
    public record Stream(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("1s") Duration initialReconnectDelay,
            @DefaultValue("60s") Duration maxReconnectDelay,
            @DefaultValue("10000") int dedupeWindow) {
    }

    @Override
    public String toString() {
        return "UnusualWhalesProperties[enabled=" + enabled + ", baseUrl=" + baseUrl + ", socketUrl=" + socketUrl
                + ", token=" + (hasToken() ? "***" : "<none>") + ", monthlyRequestBudget=" + monthlyRequestBudget
                + ", maxConcurrentRequests=" + maxConcurrentRequests + ", maxRetries=" + maxRetries
                + ", stream=" + stream + "]";
    }
}
