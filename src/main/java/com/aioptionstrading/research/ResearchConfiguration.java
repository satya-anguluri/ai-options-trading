package com.aioptionstrading.research;

import com.aioptionstrading.marketdata.unusualwhales.RequestBudget;
import com.aioptionstrading.research.optionomega.McpClient;
import com.aioptionstrading.research.optionomega.McpTransport;
import com.aioptionstrading.research.optionomega.OptionOmegaProperties;
import com.aioptionstrading.research.optionomega.OptionOmegaProvider;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires research. Option Omega is the primary provider and connects only when
 * {@code integrations.option-omega.enabled=true}. The fallback is a bean named
 * {@code researchFallback}; without one, requests Option Omega cannot run come back unavailable.
 */
@Configuration(proxyBeanMethods = false)
public class ResearchConfiguration {

    @Bean
    McpTransport optionOmegaTransport() {
        return McpTransport.jdk(Duration.ofSeconds(10));
    }

    @Bean
    OptionOmegaProvider optionOmegaProvider(OptionOmegaProperties properties, McpTransport transport,
            ObjectMapper json, Clock clock) {
        McpClient client = properties.enabled()
                ? new McpClient(properties.mcpUrl(), properties.token(), properties.requestTimeout(), transport, json)
                : null;
        return new OptionOmegaProvider(properties, client,
                new RequestBudget(properties.monthlyCallBudget(), clock), json, clock);
    }

    @Bean
    @ConditionalOnMissingBean(name = "researchFallback")
    ResearchProvider researchFallback(Clock clock) {
        return new UnavailableFallback(clock);
    }

    @Bean
    ResearchRouter researchRouter(OptionOmegaProvider optionOmegaProvider,
            @Qualifier("researchFallback") ResearchProvider researchFallback) {
        return new ResearchRouter(optionOmegaProvider, researchFallback);
    }

    @Bean
    ExperimentService experimentService(ResearchRouter researchRouter, ExperimentRepository experiments, Clock clock) {
        return new ExperimentService(researchRouter, experiments, clock);
    }
}
