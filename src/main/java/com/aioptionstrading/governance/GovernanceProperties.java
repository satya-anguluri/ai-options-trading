package com.aioptionstrading.governance;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param required when true, a decision that adds risk proceeds only with governance approval. It is
 *     always treated as true while live trading is enabled.
 * @param stubMode what the Capstead stub answers while no real adapter is configured
 */
@ConfigurationProperties("governance")
public record GovernanceProperties(
        @DefaultValue("false") boolean required,
        @DefaultValue("UNAVAILABLE") StubGovernanceGateway.Mode stubMode) {
}
