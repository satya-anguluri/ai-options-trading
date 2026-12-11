package com.aioptionstrading.marketdata.unusualwhales;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class RequestBudgetTest {

    @Test
    void resetsAtTheStartOfEachNewYorkMonth() {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2024-03-01T03:00:00Z"));
        Clock clock = new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now.get();
            }
        };
        RequestBudget budget = new RequestBudget(1, clock);

        // 03:00 UTC on 1 March is still 29 February in New York.
        assertThat(budget.tryAcquire()).isTrue();
        assertThat(budget.tryAcquire()).isFalse();

        now.set(Instant.parse("2024-03-01T05:00:00Z"));
        assertThat(budget.remainingThisMonth()).isEqualTo(1);
        assertThat(budget.tryAcquire()).isTrue();
    }

    @Test
    void noLimitMeansEveryRequestIsAllowed() {
        RequestBudget budget = new RequestBudget(null, UwTestSupport.clock());
        for (int i = 0; i < 1000; i++) {
            assertThat(budget.tryAcquire()).isTrue();
        }
        assertThat(budget.remainingThisMonth()).isNull();
        assertThat(budget.usedThisMonth()).isEqualTo(1000);
    }
}
