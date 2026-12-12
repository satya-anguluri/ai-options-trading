package com.aioptionstrading.intelligence;

import com.aioptionstrading.intelligence.discovery.DiscoveryPolicy;
import com.aioptionstrading.intelligence.discovery.UniverseRanker;
import com.aioptionstrading.intelligence.research.DisabledResearchModel;
import com.aioptionstrading.intelligence.research.GroundedResearchParser;
import com.aioptionstrading.intelligence.research.ResearchModel;
import com.aioptionstrading.marketdata.unusualwhales.UnusualWhalesMarketData;
import com.aioptionstrading.marketdata.unusualwhales.WhalesSignalPolicy;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.util.HashSet;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Wires intelligence. Reports need Unusual Whales, so the service exists only when it is enabled.
 * Research uses {@link DisabledResearchModel} until a {@link ResearchModel} bean is defined.
 */
@Configuration(proxyBeanMethods = false)
public class IntelligenceConfiguration {

    @Bean
    @ConditionalOnMissingBean(ResearchModel.class)
    ResearchModel disabledResearchModel() {
        return new DisabledResearchModel();
    }

    @Bean
    IntelligenceEngine intelligenceEngine(ResearchModel model, ObjectMapper json) {
        return new IntelligenceEngine(IntelligencePolicy.defaults(), model, new GroundedResearchParser(json));
    }

    @Bean
    @ConditionalOnProperty(prefix = "integrations.unusual-whales", name = "enabled", havingValue = "true")
    IntelligenceService intelligenceService(UnusualWhalesMarketData data, IntelligenceProperties properties,
            IntelligenceEngine engine, IntelligenceReportRepository reports, ObjectMapper json, Clock clock) {
        UnusualWhalesIntelligenceSource source = new UnusualWhalesIntelligenceSource(data,
                new UniverseRanker(DiscoveryPolicy.defaults()), WhalesSignalPolicy.defaults(),
                new UnusualWhalesIntelligenceSource.Settings(properties.seeds(), new HashSet<>(properties.etfs()),
                        properties.poolSize(), properties.flowLookback(), properties.newsPerTicker(),
                        IntelligencePolicy.defaults().ivMaxAge()),
                clock);
        return new IntelligenceService(source, engine, reports, json, clock);
    }

    /**
     * Scheduling is switched on only with the schedule, so nothing else starts running on a timer. It
     * also needs Unusual Whales, since the scheduled service exists only then; turning the schedule on
     * without it leaves the schedule off instead of stopping the application from starting.
     */
    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ConditionalOnProperty(name = {"intelligence.schedule-enabled", "integrations.unusual-whales.enabled"},
            havingValue = "true")
    static class Schedule {

        @Bean
        IntelligenceScheduler intelligenceScheduler(IntelligenceService service) {
            return new IntelligenceScheduler(service);
        }
    }
}
