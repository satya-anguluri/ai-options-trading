package com.aioptionstrading.reporting;

import static com.aioptionstrading.reporting.LedgerFixtures.QQQ;
import static com.aioptionstrading.reporting.LedgerFixtures.SPY;
import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.decision.EvidenceType;
import com.aioptionstrading.performance.PeriodType;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class PerformanceReporterTest {

    static final LocalDate MON = LocalDate.of(2026, 12, 14);
    static final LocalDate TUE = MON.plusDays(1);
    static final LocalDate NEXT_MON = MON.plusDays(7);
    static final LocalDate JAN = LocalDate.of(2027, 1, 4);

    private final LedgerFixtures f = new LedgerFixtures()
            .cost(MON, "4").buy(MON, SPY, 6, "0.80").equity(MON, 16, "4996.10")
            .cost(TUE, "4").sell(TUE, SPY, 6, "1.70").equity(TUE, 16, "5532.20")
            .cost(NEXT_MON, "4").buy(NEXT_MON, QQQ, 2, "1.00").equity(NEXT_MON, 16, "5450.00")
            .cost(JAN, "4").sell(JAN, QQQ, 2, "0.40").equity(JAN, 16, "5410.30");

    @Test
    void dailyPeriodsAddUpToTheLedger() {
        PerformanceReport daily = PerformanceReporter.report(f.ledger, PeriodType.DAILY, EvidenceType.PAPER);
        assertThat(daily.periods()).hasSize(4);
        assertThat(daily.reconciles()).isTrue();
        assertThat(daily.totalNet()).isEqualByComparingTo("394.30"); // 5410.30 - 5000 - 16
        assertThat(daily.periods().get(0).net()).isEqualByComparingTo("-7.90"); // -3.90 trading, -4 cost
        assertThat(daily.periods().get(1).trades()).singleElement()
                .satisfies(t -> assertThat(t.pnl()).isEqualByComparingTo("532.20"));
        assertThat(daily.periods()).allSatisfy(p -> assertThat(p.label()).isEqualTo(EvidenceType.PAPER));
    }

    @Test
    void weeklyAndMonthlyKeepEveryWinAndLoss() {
        PerformanceReport weekly = PerformanceReporter.report(f.ledger, PeriodType.WEEKLY, EvidenceType.PAPER);
        assertThat(weekly.periods()).extracting(PeriodPerformance::start)
                .containsExactly(MON, NEXT_MON, JAN);
        assertThat(weekly.periods().get(0).wins()).isEqualTo(1);
        assertThat(weekly.reconciles()).isTrue();

        PerformanceReport monthly = PerformanceReporter.report(f.ledger, PeriodType.MONTHLY, EvidenceType.PAPER);
        assertThat(monthly.periods()).hasSize(2);
        assertThat(monthly.periods().get(1).losses()).isEqualTo(1);
        assertThat(monthly.periods().get(1).trades().get(0).pnl()).isEqualByComparingTo("-122.60");
        assertThat(monthly.periods().get(0).commissions()).isEqualByComparingTo("9.10");
        assertThat(monthly.periods().get(1).maxDrawdown()).isPositive();
        assertThat(monthly.totalNet()).isEqualByComparingTo(monthly.ledgerNet());
    }
}
