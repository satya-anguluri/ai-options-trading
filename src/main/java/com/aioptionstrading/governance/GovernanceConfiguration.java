package com.aioptionstrading.governance;

import com.aioptionstrading.audit.EvidenceService;
import com.aioptionstrading.config.TradingEnvironmentGuard;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Uses the Capstead stub unless a real {@link GovernanceGateway} bean is defined. */
@Configuration(proxyBeanMethods = false)
public class GovernanceConfiguration {

    @Bean
    @ConditionalOnMissingBean(GovernanceGateway.class)
    GovernanceGateway capsteadStub(GovernanceProperties properties) {
        return new StubGovernanceGateway(properties.stubMode());
    }

    @Bean
    GovernanceService governanceService(GovernanceGateway gateway, GovernanceProperties properties,
            TradingEnvironmentGuard environment, EvidenceService evidence) {
        return new GovernanceService(gateway, properties, environment, evidence);
    }
}
