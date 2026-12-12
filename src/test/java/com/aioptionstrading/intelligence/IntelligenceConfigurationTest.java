package com.aioptionstrading.intelligence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class IntelligenceConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(IntelligenceConfiguration.Schedule.class);

    @Test
    void theScheduleStaysOffWithoutUnusualWhalesInsteadOfStoppingStartup() {
        runner.withPropertyValues("intelligence.schedule-enabled=true").run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx).doesNotHaveBean(IntelligenceScheduler.class);
        });
        runner.withPropertyValues("intelligence.schedule-enabled=true", "integrations.unusual-whales.enabled=false")
                .run(ctx -> assertThat(ctx).hasNotFailed().doesNotHaveBean(IntelligenceScheduler.class));
    }

    @Test
    void theScheduleRunsWhenBothAreOn() {
        runner.withBean(IntelligenceService.class, () -> mock(IntelligenceService.class))
                .withPropertyValues("intelligence.schedule-enabled=true", "integrations.unusual-whales.enabled=true")
                .run(ctx -> assertThat(ctx).hasSingleBean(IntelligenceScheduler.class));
        runner.withPropertyValues("integrations.unusual-whales.enabled=true")
                .run(ctx -> assertThat(ctx).doesNotHaveBean(IntelligenceScheduler.class));
    }
}
