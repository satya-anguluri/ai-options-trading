package com.aioptionstrading.arena;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class MetricsAndPromotionTest {

    private static Trade t(int day, double pnl) {
        LocalDate d = LocalDate.of(2026, 1, 1).plusDays(day);
        return new Trade("X", d, d, 1, 1, 1, 0, pnl, "e", "x");
    }

    @Test
    void measuresDrawdownStreaksAndExpectancyAfterCosts() {
        Simulator.Result r = new Simulator.Result(List.of(t(1, 100), t(2, -50), t(3, -50), t(4, -20), t(5, 80)),
                List.of(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 2), LocalDate.of(2026, 1, 3)),
                List.of(1100.0, 880.0, 1060.0), 10, 5, 500, 0);
        Metrics m = Metrics.of(r, 1000);
        assertThat(m.trades()).isEqualTo(5);
        assertThat(m.longestLosingStreak()).isEqualTo(3);
        assertThat(m.expectancy()).isEqualTo(12.0);
        assertThat(m.expectancyAfterCosts()).isEqualTo(10.0);
        assertThat(m.maxDrawdown()).isEqualTo(0.2);
        assertThat(m.maxDrawdownDollars()).isEqualTo(220.0);
        assertThat(m.netPnl()).isEqualTo(60.0);
        assertThat(m.smallSample()).isTrue();
    }

    @Test
    void promotesToPaperOnlyWhenEveryCriterionIsMet() {
        PromotionCriteria c = PromotionCriteria.defaults();
        Metrics good = new Metrics(40, 0.5, 900, 25, 20, 0.1, 500, 1.2, 1.5, 4, 3, 50, 100, 0, false);
        Metrics thin = new Metrics(12, 0.5, 900, 25, 20, 0.1, 500, 1.2, 1.5, 4, 3, 50, 100, 0, true);
        Metrics deep = new Metrics(40, 0.5, 900, 25, 20, 0.4, 500, 1.2, 1.5, 4, 3, 50, 100, 0, false);
        assertThat(c.judge(good).promoteToPaper()).isTrue();
        assertThat(c.judge(thin).reasons()).anyMatch(s -> s.contains("fewer than 30"));
        assertThat(c.judge(deep).reasons()).anyMatch(s -> s.contains("Drawdown"));
    }
}
