package com.aioptionstrading.broker.alpaca;

import com.aioptionstrading.broker.Broker;
import com.aioptionstrading.broker.OrderSubmission;
import com.aioptionstrading.broker.Sleeper;
import com.aioptionstrading.config.TradingProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the Alpaca paper broker. Nothing connects unless {@code integrations.alpaca.enabled=true},
 * and then only to Alpaca's paper environment with the paper keys.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "integrations.alpaca", name = "enabled", havingValue = "true")
public class AlpacaConfiguration {

    @Bean
    AlpacaPaperBroker alpacaPaperBroker(TradingProperties trading, AlpacaProperties properties, Clock clock,
            ObjectMapper json) {
        return AlpacaPaperBroker.create(trading, properties, AlpacaHttp.jdk(Duration.ofSeconds(10)), clock,
                Sleeper.REAL, json);
    }

    @Bean
    OrderSubmission orderSubmission(Broker broker, AlpacaProperties properties) {
        return new OrderSubmission(broker, properties.reconcileLookups(), properties.reconcilePause(), Sleeper.REAL);
    }
}
