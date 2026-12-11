package com.aioptionstrading.marketdata.unusualwhales;

import com.aioptionstrading.marketdata.ProviderHealth;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Shows Unusual Whales data health on the health endpoint. Degraded data reports UP with
 * {@code degraded=true}, and an outage reports DOWN. The readiness probe does not include this
 * indicator, so a provider outage marks data as degraded without taking the service offline.
 */
@Component("unusualWhales")
public class UnusualWhalesHealthIndicator implements HealthIndicator {

    private final ProviderHealth health;

    public UnusualWhalesHealthIndicator(ProviderHealth unusualWhalesProviderHealth) {
        this.health = unusualWhalesProviderHealth;
    }

    @Override
    public Health health() {
        ProviderHealth.Snapshot s = health.snapshot();
        Health.Builder builder = switch (s.status()) {
            case DISABLED, UNKNOWN -> Health.unknown();
            case UP -> Health.up();
            case DEGRADED -> Health.up().withDetail("degraded", true);
            case DOWN -> Health.down();
        };
        builder.withDetail("state", s.status().name())
                .withDetail("consecutiveFailures", s.consecutiveFailures());
        if (s.lastSuccessAt() != null) {
            builder.withDetail("lastSuccessAt", s.lastSuccessAt().toString());
        }
        if (s.lastFailureAt() != null) {
            builder.withDetail("lastFailureAt", s.lastFailureAt().toString())
                    .withDetail("lastFailure", s.lastFailureReason());
        }
        if (s.streamExpected()) {
            builder.withDetail("streamConnected", s.streamConnected());
        }
        return builder.build();
    }
}
