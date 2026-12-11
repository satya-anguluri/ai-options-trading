package com.aioptionstrading.config;

import com.aioptionstrading.account.TradingMode;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Runtime trading environment.
 *
 * <p>Paper and live settings live under separate keys ({@code trading.paper.*} and
 * {@code trading.live.*}) and are fed from separate environment variables or secrets, so one
 * deployment never needs the other's credentials. The runtime defaults to {@link TradingMode#PAPER}
 * and live trading is off unless {@code trading.live.enabled} is set explicitly.
 */
@ConfigurationProperties("trading")
public record TradingProperties(
        @DefaultValue("PAPER") TradingMode mode,
        @DefaultValue Environment paper,
        @DefaultValue LiveEnvironment live) {

    /** Connection settings for the paper (simulated) brokerage environment. */
    public record Environment(String brokerBaseUrl, BrokerCredentials credentials) {

        public Environment {
            credentials = credentials == null ? BrokerCredentials.NONE : credentials;
        }
    }

    /** Connection settings for the live brokerage environment, plus the explicit opt-in switch. */
    public record LiveEnvironment(
            @DefaultValue("false") boolean enabled, String brokerBaseUrl, BrokerCredentials credentials) {

        public LiveEnvironment {
            credentials = credentials == null ? BrokerCredentials.NONE : credentials;
        }
    }

    /** API credentials. {@link #toString()} never prints the secret. */
    public record BrokerCredentials(String keyId, String secret) {

        public static final BrokerCredentials NONE = new BrokerCredentials(null, null);

        public boolean isPresent() {
            return hasText(keyId) || hasText(secret);
        }

        private static boolean hasText(String value) {
            return value != null && !value.isBlank();
        }

        @Override
        public String toString() {
            return "BrokerCredentials[keyId=" + (hasText(keyId) ? "***" : "<none>")
                    + ", secret=" + (hasText(secret) ? "***" : "<none>") + "]";
        }
    }
}
