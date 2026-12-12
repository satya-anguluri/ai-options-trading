package com.aioptionstrading.research;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ResearchRouterTest {

    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-12T15:00:00Z"), ZoneOffset.UTC);
    static final BacktestRequest CALENDAR = new BacktestRequest(StrategyKind.CALENDAR, "QQQ", LocalDate.of(2022, 1, 1),
            LocalDate.of(2023, 1, 1), Map.of(), BigDecimal.ONE, BigDecimal.ZERO, new BigDecimal("50000"));

    /** A provider that supports the given strategies and returns a fixed result. */
    record Stub(String name, Set<StrategyKind> supports, boolean usable) implements ResearchProvider {
        @Override
        public ResearchCapabilities discover() {
            return new ResearchCapabilities(name, CLOCK.instant(), List.of(), supports, List.of(), null, null,
                    usable ? List.of() : List.of("down"));
        }

        @Override
        public ResearchOutcome run(BacktestRequest request, String reference) {
            return new ResearchOutcome(ResearchOutcome.Status.COMPLETED, name, reference,
                    new BacktestMetrics(4, null, BigDecimal.TEN, null, null, null), "{}", List.of("ran"));
        }
    }

    @Test
    void usesThePrimaryWhenItCovers() {
        var r = new ResearchRouter(new Stub("p", Set.of(StrategyKind.CALENDAR), true), new UnavailableFallback(CLOCK))
                .route(CALENDAR, "rr");
        assertThat(r.outcome().provider()).isEqualTo("p");
        assertThat(r.outcome().status()).isEqualTo(ResearchOutcome.Status.COMPLETED);
    }

    @Test
    void sendsUnsupportedStrategiesToAPluggedInFallback() {
        var r = new ResearchRouter(new Stub("p", Set.of(), true), new Stub("quant", Set.of(StrategyKind.CALENDAR), true))
                .route(CALENDAR, "rr");
        assertThat(r.outcome().provider()).isEqualTo("quant");
        assertThat(r.outcome().reasons().get(0)).startsWith("Routed to quant: p has no verified support for CALENDAR");
    }

    @Test
    void withNoFallbackItSaysUnsupportedAndProducesNoResult() {
        var r = new ResearchRouter(new Stub("p", Set.of(), true), new UnavailableFallback(CLOCK)).route(CALENDAR, "rr");
        assertThat(r.outcome().status()).isEqualTo(ResearchOutcome.Status.UNSUPPORTED);
        assertThat(r.outcome().metrics().empty()).isTrue();
        assertThat(r.outcome().reasons()).hasSize(2);
    }

    @Test
    void aDownPrimaryWithNoFallbackIsUnavailable() {
        var r = new ResearchRouter(new Stub("p", Set.of(StrategyKind.CALENDAR), false), new UnavailableFallback(CLOCK))
                .route(CALENDAR, "rr");
        assertThat(r.outcome().status()).isEqualTo(ResearchOutcome.Status.UNAVAILABLE);
    }
}
