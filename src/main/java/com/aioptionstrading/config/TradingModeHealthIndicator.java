package com.aioptionstrading.config;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/** Reports the runtime trading mode on the health endpoint, so a monitor can alarm on a surprise. */
@Component("tradingMode")
public class TradingModeHealthIndicator implements HealthIndicator {

    private final TradingEnvironmentGuard guard;

    public TradingModeHealthIndicator(TradingEnvironmentGuard guard) {
        this.guard = guard;
    }

    @Override
    public Health health() {
        return Health.up()
                .withDetail("mode", guard.runtimeMode().name())
                .withDetail("liveTradingEnabled", guard.liveTradingEnabled())
                .build();
    }
}
