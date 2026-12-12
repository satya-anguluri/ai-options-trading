package com.aioptionstrading.broker.alpaca;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings for the Alpaca paper brokerage. The integration is off unless
 * {@code integrations.alpaca.enabled=true}. The address and keys come from
 * {@code trading.paper.*} (the {@code TRADING_PAPER_BROKER_*} environment variables), so live keys
 * are never read by this integration.
 *
 * @param requestsPerMinute Alpaca allows 200 trading API requests a minute per account; the
 *                          client paces itself to stay under this
 */
@ConfigurationProperties("integrations.alpaca")
public record AlpacaProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("190") int requestsPerMinute,
        @DefaultValue("3") int maxRetries,
        @DefaultValue("500ms") Duration initialBackoff,
        @DefaultValue("10s") Duration maxBackoff,
        @DefaultValue("15s") Duration requestTimeout,
        @DefaultValue("5") int reconcileLookups,
        @DefaultValue("2s") Duration reconcilePause) {

    public AlpacaProperties {
        if (requestsPerMinute < 1 || requestsPerMinute > 200) {
            throw new IllegalArgumentException("requestsPerMinute must be between 1 and 200");
        }
        if (maxRetries < 0) {
            throw new IllegalArgumentException("maxRetries cannot be negative");
        }
        if (reconcileLookups < 1) {
            throw new IllegalArgumentException("reconcileLookups must be at least 1");
        }
    }

    public static AlpacaProperties defaults() {
        return new AlpacaProperties(false, 190, 3, Duration.ofMillis(500), Duration.ofSeconds(10),
                Duration.ofSeconds(15), 5, Duration.ofSeconds(2));
    }
}
