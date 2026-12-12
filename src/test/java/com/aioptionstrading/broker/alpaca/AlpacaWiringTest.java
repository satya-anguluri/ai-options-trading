package com.aioptionstrading.broker.alpaca;

import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.broker.Broker;
import com.aioptionstrading.broker.OrderSubmission;
import com.aioptionstrading.config.ClockConfig;
import com.aioptionstrading.config.TradingProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

class AlpacaWiringTest {

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties({AlpacaProperties.class, TradingProperties.class})
    static class Support {
        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Support.class, ClockConfig.class, AlpacaConfiguration.class);

    @Test
    void offByDefault() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(Broker.class);
            assertThat(context).doesNotHaveBean(OrderSubmission.class);
        });
    }

    @Test
    void enabledWithPaperKeysBuildsThePaperBroker() {
        runner.withPropertyValues("integrations.alpaca.enabled=true",
                "trading.paper.credentials.key-id=" + AlpacaTestSupport.KEY_ID,
                "trading.paper.credentials.secret=" + AlpacaTestSupport.SECRET).run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(Broker.class)).isInstanceOf(AlpacaPaperBroker.class);
                    assertThat(context).hasSingleBean(OrderSubmission.class);
                    assertThat(context.getBean(Broker.class).capabilities().paper()).isTrue();
                });
    }

    @Test
    void enabledWithoutPaperKeysStopsStartup() {
        runner.withPropertyValues("integrations.alpaca.enabled=true").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("paper key id");
        });
    }

    @Test
    void enabledInALiveRuntimeStopsStartup() {
        runner.withPropertyValues("integrations.alpaca.enabled=true", "trading.mode=LIVE", "trading.live.enabled=true",
                "trading.live.credentials.key-id=" + AlpacaTestSupport.KEY_ID,
                "trading.live.credentials.secret=" + AlpacaTestSupport.SECRET).run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("trading.mode=PAPER");
                });
    }

    @Test
    void enabledWithTheLiveAddressStopsStartup() {
        runner.withPropertyValues("integrations.alpaca.enabled=true",
                "trading.paper.broker-base-url=https://api.alpaca.markets",
                "trading.paper.credentials.key-id=" + AlpacaTestSupport.KEY_ID,
                "trading.paper.credentials.secret=" + AlpacaTestSupport.SECRET).run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("paper-api.alpaca.markets");
                });
    }
}
