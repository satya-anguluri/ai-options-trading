package com.aioptionstrading.marketdata.unusualwhales;

import com.aioptionstrading.marketdata.ProviderHealth;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the Unusual Whales integration. Nothing connects unless
 * {@code integrations.unusual-whales.enabled=true}; the stream also needs
 * {@code integrations.unusual-whales.stream.enabled=true}. Enabling either without a token stops
 * startup with a message naming the missing variable.
 */
@Configuration(proxyBeanMethods = false)
public class UnusualWhalesConfiguration {

    @Bean
    ProviderHealth unusualWhalesProviderHealth(UnusualWhalesProperties properties, Clock clock) {
        return new ProviderHealth(UnusualWhalesClient.PROVIDER, properties.enabled(), clock);
    }

    @Bean
    @ConditionalOnProperty(prefix = "integrations.unusual-whales", name = "enabled", havingValue = "true")
    UnusualWhalesClient unusualWhalesClient(UnusualWhalesProperties properties, ProviderHealth unusualWhalesProviderHealth,
            ObjectMapper json, Clock clock) {
        return new UnusualWhalesClient(properties, UwHttpTransport.jdk(Duration.ofSeconds(10)),
                new RequestBudget(properties.monthlyRequestBudget(), clock), unusualWhalesProviderHealth,
                UnusualWhalesClient.Sleeper.REAL, json);
    }

    @Bean
    @ConditionalOnProperty(prefix = "integrations.unusual-whales", name = "enabled", havingValue = "true")
    UnusualWhalesMarketData unusualWhalesMarketData(UnusualWhalesClient client, Clock clock) {
        return new UnusualWhalesMarketData(client, clock);
    }

    @Bean
    @ConditionalOnProperty(prefix = "integrations.unusual-whales", name = "enabled", havingValue = "true")
    UnusualWhalesStrategyInputs unusualWhalesStrategyInputs(UnusualWhalesMarketData marketData, Clock clock) {
        return new UnusualWhalesStrategyInputs(marketData, WhalesSignalPolicy.defaults(),
                InputFreshness.defaults(), clock);
    }

    @Bean(destroyMethod = "shutdownNow")
    @ConditionalOnProperty(prefix = "integrations.unusual-whales", name = {"enabled", "stream.enabled"},
            havingValue = "true")
    ScheduledExecutorService unusualWhalesReconnects() {
        return Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "uw-stream-reconnect");
            thread.setDaemon(true);
            return thread;
        });
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "integrations.unusual-whales", name = {"enabled", "stream.enabled"},
            havingValue = "true")
    UwSocket.Connector unusualWhalesSocketConnector() {
        return UwSocket.jdk(Duration.ofSeconds(10));
    }

    @Bean
    @ConditionalOnProperty(prefix = "integrations.unusual-whales", name = {"enabled", "stream.enabled"},
            havingValue = "true")
    UnusualWhalesStream unusualWhalesStream(UnusualWhalesProperties properties,
            ProviderHealth unusualWhalesProviderHealth, ObjectMapper json, Clock clock,
            ScheduledExecutorService unusualWhalesReconnects, UwSocket.Connector unusualWhalesSocketConnector) {
        return new UnusualWhalesStream(properties, unusualWhalesSocketConnector, unusualWhalesProviderHealth,
                json, clock, (task, delay) -> unusualWhalesReconnects.schedule(task, delay.toMillis(),
                        TimeUnit.MILLISECONDS));
    }
}
