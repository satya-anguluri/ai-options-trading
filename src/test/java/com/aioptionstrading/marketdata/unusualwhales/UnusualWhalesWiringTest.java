package com.aioptionstrading.marketdata.unusualwhales;

import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.config.ClockConfig;
import com.aioptionstrading.marketdata.ProviderHealth;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.health.Status;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

class UnusualWhalesWiringTest {

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(UnusualWhalesProperties.class)
    static class Support {
        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Support.class, ClockConfig.class, UnusualWhalesConfiguration.class,
                    UnusualWhalesHealthIndicator.class);

    @Test
    void offByDefaultAndReportsUnknownHealth() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(UnusualWhalesClient.class);
            assertThat(context).doesNotHaveBean(UnusualWhalesStrategyInputs.class);
            assertThat(context).doesNotHaveBean(UnusualWhalesStream.class);
            assertThat(context.getBean(UnusualWhalesHealthIndicator.class).health().getStatus())
                    .isEqualTo(Status.UNKNOWN);
        });
    }

    @Test
    void enabledWithoutATokenStopsStartupWithAClearMessage() {
        runner.withPropertyValues("integrations.unusual-whales.enabled=true").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("UW_API_TOKEN");
        });
    }

    @Test
    void enabledWithATokenBuildsTheRestClientButNoStream() {
        runner.withPropertyValues("integrations.unusual-whales.enabled=true",
                "integrations.unusual-whales.token=" + UwTestSupport.TOKEN,
                "integrations.unusual-whales.monthly-request-budget=24000").run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(UnusualWhalesMarketData.class);
                    assertThat(context).hasSingleBean(UnusualWhalesStrategyInputs.class);
                    assertThat(context).doesNotHaveBean(UnusualWhalesStream.class);
                    assertThat(context.getBean(UnusualWhalesClient.class).budget().remainingThisMonth())
                            .isEqualTo(24000);
                    assertThat(context.getBean(UnusualWhalesProperties.class).toString())
                            .doesNotContain(UwTestSupport.TOKEN);
                });
    }

    @Test
    void streamIsBuiltOnlyWhenAlsoSwitchedOn() {
        // A fake connector, so starting the context never opens a real connection.
        List<URI> connections = new ArrayList<>();
        UwSocket.Connector fake = (uri, headers, listener) -> {
            connections.add(uri);
            return CompletableFuture.completedFuture(new UwSocket() {
                @Override
                public void send(String text) {
                }

                @Override
                public void close() {
                }
            });
        };
        runner.withBean(UwSocket.Connector.class, () -> fake).withPropertyValues("integrations.unusual-whales.enabled=true",
                "integrations.unusual-whales.token=" + UwTestSupport.TOKEN,
                "integrations.unusual-whales.stream.enabled=true").run(context -> {
                    assertThat(context).hasSingleBean(UnusualWhalesStream.class);
                    assertThat(context.getBean(UnusualWhalesStream.class).isAutoStartup()).isTrue();
                    assertThat(context.getBean(UnusualWhalesStream.class).isConnected()).isTrue();
                    assertThat(connections).singleElement()
                            .satisfies(uri -> assertThat(uri.getHost()).isEqualTo("api.unusualwhales.com"));
                });
    }

    @Test
    void healthShowsDegradedAndDownData() {
        ProviderHealth health = new ProviderHealth(UnusualWhalesClient.PROVIDER, true, UwTestSupport.clock());
        UnusualWhalesHealthIndicator indicator = new UnusualWhalesHealthIndicator(health);

        health.recordSuccess();
        assertThat(indicator.health().getStatus()).isEqualTo(Status.UP);

        health.recordFailure("Status 503 from /api/news/headlines");
        assertThat(indicator.health().getStatus()).isEqualTo(Status.UP);
        assertThat(indicator.health().getDetails()).containsEntry("degraded", true).containsEntry("state", "DEGRADED");

        health.recordFailure("again");
        health.recordFailure("again");
        assertThat(indicator.health().getStatus()).isEqualTo(Status.DOWN);
    }
}
