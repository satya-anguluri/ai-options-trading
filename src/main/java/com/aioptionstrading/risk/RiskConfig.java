package com.aioptionstrading.risk;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RiskConfig {

    @Bean
    public RiskPolicy riskPolicy() {
        return RiskPolicy.defaults();
    }

    @Bean
    public CapitalGuardian capitalGuardian(RiskPolicy policy) {
        return new CapitalGuardian(policy);
    }
}
