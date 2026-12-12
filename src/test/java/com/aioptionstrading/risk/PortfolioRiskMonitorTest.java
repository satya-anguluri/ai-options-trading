package com.aioptionstrading.risk;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class PortfolioRiskMonitorTest {

    static final Instant NOW = Instant.parse("2027-01-04T15:00:00Z");
    final PortfolioRiskMonitor monitor = new PortfolioRiskMonitor(RiskPolicy.defaults(), FinancingPolicy.defaults());

    static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    static Exposure spread(String underlying, String sector, String group, String maxLoss) {
        return new Exposure(underlying, sector, group, d(maxLoss), d("20"), d("5"), d("250"));
    }

    static RiskState state(List<Exposure> exposures, String equity, String peak, String pnlToday) {
        return new RiskState(NOW.minusSeconds(30), d(equity), d(peak), d(pnlToday), d("90000"), d("0"), d("0"),
                d("90000"), exposures, true);
    }

    static List<RiskBreach.Kind> kinds(RiskAssessment a) {
        return a.breaches().stream().map(RiskBreach::kind).toList();
    }

    @Test
    void aHealthyPortfolioIsWithinLimits() {
        RiskAssessment a = monitor.assess(state(List.of(spread("XYZ", "Tech", "megacap", "1500")), "100000",
                "100000", "-200"), MarginUsage.none(), NOW);
        assertThat(a.withinLimits()).isTrue();
        assertThat(a.policyVersion()).isEqualTo("risk-2026.12.0+financing-2026.12.0");
    }

    @Test
    void unknownUnreconciledOrStaleStateIsAHardBreach() {
        assertThat(kinds(monitor.assess(null, null, NOW))).containsExactly(RiskBreach.Kind.STATE_UNKNOWN);

        RiskState s = state(List.of(), "100000", "100000", "0");
        RiskState unreconciled = new RiskState(s.asOf(), s.equity(), s.peakEquity(), s.pnlToday(), s.settledCash(),
                s.collateral(), s.pendingOrderCash(), s.buyingPower(), List.of(), false);
        assertThat(monitor.assess(unreconciled, null, NOW).hard()).extracting(RiskBreach::kind)
                .containsExactly(RiskBreach.Kind.STATE_UNKNOWN);
        assertThat(monitor.assess(s, null, NOW.plusSeconds(600)).hard()).extracting(RiskBreach::kind)
                .containsExactly(RiskBreach.Kind.STATE_STALE);
        assertThat(monitor.assess(s, null, NOW.minusSeconds(3600)).hard()).extracting(RiskBreach::kind)
                .containsExactly(RiskBreach.Kind.STATE_STALE);
    }

    @Test
    void dailyLossUsesCurrentEquityLikeTheGuardianAndHaltsAtTheBoundary() {
        // 3,000 lost leaving 100,000: 3.0% of current equity, the same figure CapitalGuardian stops at.
        RiskAssessment a = monitor.assess(state(List.of(), "100000", "103000", "-3000"), null, NOW);
        assertThat(a.hard()).extracting(RiskBreach::kind).contains(RiskBreach.Kind.DAILY_LOSS);
        assertThat(monitor.assess(state(List.of(), "100000", "103000", "-2999"), null, NOW).hard())
                .extracting(RiskBreach::kind).doesNotContain(RiskBreach.Kind.DAILY_LOSS);
    }

    @Test
    void oneOversizedPositionIsASoftBreachEvenWithinConcentrationLimits() {
        Exposure leg1 = new Exposure("XYZ", "Tech", "megacap", d("2000"), d("20"), d("5"), d("250"), "pos-1");
        Exposure leg2 = new Exposure("XYZ", "Tech", "megacap", d("1000"), d("20"), d("5"), d("250"), "pos-1");
        RiskAssessment a = monitor.assess(state(List.of(leg1, leg2), "100000", "100000", "0"), null, NOW);
        assertThat(a.hard()).isEmpty();
        assertThat(a.soft()).extracting(RiskBreach::kind, RiskBreach::scope).containsExactly(
                org.assertj.core.groups.Tuple.tuple(RiskBreach.Kind.POSITION_LOSS, "pos-1"));
        assertThat(a.soft().get(0).detail()).isEqualTo("Worst-case loss in position pos-1 is 3.0% of equity");
    }

    @Test
    void maintenanceShortfallWithoutACashLoanIsHard() {
        MarginUsage m = new MarginUsage(true, d("0"), d("0"), d("40000"), d("30000"));
        assertThat(monitor.assess(state(List.of(), "100000", "100000", "0"), m, NOW).hard())
                .extracting(RiskBreach::kind).containsExactly(RiskBreach.Kind.MAINTENANCE_CUSHION);
    }

    @Test
    void drawdownAndDailyLossPastTheirLimitsAreHard() {
        RiskAssessment a = monitor.assess(state(List.of(), "84000", "100000", "-3000"), null, NOW);
        assertThat(a.hard()).extracting(RiskBreach::kind)
                .containsExactly(RiskBreach.Kind.DRAWDOWN, RiskBreach.Kind.DAILY_LOSS);
        assertThat(a.hard().get(0).detail()).isEqualTo("Drawdown from peak is 16.0%");
        assertThat(a.hard().get(1).actual()).isEqualByComparingTo("0.035714");
    }

    @Test
    void driftedConcentrationNamesWhatToReduce() {
        RiskAssessment a = monitor.assess(state(List.of(
                spread("XYZ", "Tech", "megacap", "4000"), spread("XYZ", "Tech", "megacap", "2000"),
                spread("ABC", "Tech", "megacap", "5000")), "100000", "100000", "0"), null, NOW);

        assertThat(a.hard()).isEmpty();
        assertThat(a.soft()).extracting(RiskBreach::kind, RiskBreach::scope).containsExactly(
                org.assertj.core.groups.Tuple.tuple(RiskBreach.Kind.UNDERLYING_CONCENTRATION, "XYZ"),
                org.assertj.core.groups.Tuple.tuple(RiskBreach.Kind.CORRELATED_CONCENTRATION, "megacap"));
        assertThat(a.soft().get(0).detail()).isEqualTo("Worst-case loss in XYZ is 6.0% of equity");
    }

    @Test
    void greeksStressReserveAndPositionCountAreSoft() {
        Exposure big = new Exposure("QQQ", "Index", "index", d("1000"), d("600"), d("-1200"), d("11000"));
        RiskState s = new RiskState(NOW, d("100000"), d("100000"), d("0"), d("30000"), d("15000"), d("0"), d("30000"),
                java.util.Collections.nCopies(11, big), true);

        assertThat(kinds(monitor.assess(s, null, NOW))).containsExactlyInAnyOrder(RiskBreach.Kind.NET_DELTA,
                RiskBreach.Kind.NET_VEGA, RiskBreach.Kind.STRESS_LOSS, RiskBreach.Kind.CASH_RESERVE,
                RiskBreach.Kind.OPEN_POSITIONS, RiskBreach.Kind.UNDERLYING_CONCENTRATION,
                RiskBreach.Kind.CORRELATED_CONCENTRATION);
    }

    @Test
    void borrowingWithoutMarginTurnedOnIsHard() {
        MarginUsage m = new MarginUsage(false, d("5000"), d("0.08"), d("0"), d("0"));
        assertThat(monitor.assess(state(List.of(), "100000", "100000", "0"), m, NOW).hard())
                .extracting(RiskBreach::kind).containsExactly(RiskBreach.Kind.UNAUTHORIZED_BORROWING);
    }

    @Test
    void enabledMarginIsWatchedForSizeCostAndCushion() {
        MarginUsage m = new MarginUsage(true, d("30000"), d("0.12"), d("40000"), d("50000"));
        RiskAssessment a = monitor.assess(state(List.of(), "100000", "100000", "0"), m, NOW);

        assertThat(kinds(a)).containsExactly(RiskBreach.Kind.BORROWING, RiskBreach.Kind.FINANCING_RATE,
                RiskBreach.Kind.MAINTENANCE_CUSHION);
        assertThat(m.dailyInterest()).isEqualByComparingTo("10.00");
        assertThat(a.breaches().get(1).detail()).contains("costing 10.00 a day");
        assertThat(a.hard()).extracting(RiskBreach::kind).containsExactly(RiskBreach.Kind.MAINTENANCE_CUSHION);
    }

    @Test
    void modestEnabledMarginIsFine() {
        MarginUsage m = new MarginUsage(true, d("10000"), d("0.07"), d("20000"), d("100000"));
        assertThat(monitor.assess(state(List.of(), "100000", "100000", "0"), m, NOW).withinLimits()).isTrue();
    }
}
