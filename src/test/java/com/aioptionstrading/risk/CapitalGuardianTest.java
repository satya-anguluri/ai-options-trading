package com.aioptionstrading.risk;

import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.decision.DecisionType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class CapitalGuardianTest {

    private static final Instant NOW = Instant.parse("2027-01-04T15:00:00Z");
    private final CapitalGuardian guardian = new CapitalGuardian(RiskPolicy.defaults());

    /** $100,000 equity, all cash, nothing open. */
    static RiskState flat() {
        return state(List.of(), "100000", "100000", "0", "100000", "0");
    }

    static RiskState state(List<Exposure> exposures, String equity, String peak, String pnlToday, String settledCash,
            String collateral) {
        return new RiskState(NOW.minusSeconds(30), new BigDecimal(equity), new BigDecimal(peak),
                new BigDecimal(pnlToday), new BigDecimal(settledCash), new BigDecimal(collateral), BigDecimal.ZERO,
                new BigDecimal(settledCash), exposures, true);
    }

    /** A defined-risk spread: $300 max loss, $300 cash, 20 delta, 5 vega, $250 stress loss per unit. */
    static TradeProposal spread(DecisionType action, int quantity) {
        return new TradeProposal(action, "XYZ", "Tech", "megacap", quantity, new BigDecimal("300"),
                new BigDecimal("300"), new BigDecimal("20"), new BigDecimal("5"), new BigDecimal("250"), true, true);
    }

    /** The same spread, added to an existing position. */
    static TradeProposal addTo(String positionId, int quantity) {
        return new TradeProposal(DecisionType.ADD, "XYZ", "Tech", "megacap", quantity, new BigDecimal("300"),
                new BigDecimal("300"), new BigDecimal("20"), new BigDecimal("5"), new BigDecimal("250"), true, true,
                positionId);
    }

    static Exposure exposure(String underlying, String maxLoss, String delta) {
        return new Exposure(underlying, "Tech", "megacap", new BigDecimal(maxLoss), new BigDecimal(delta),
                BigDecimal.ZERO, new BigDecimal(maxLoss));
    }

    @Test
    void approvesWithinAllLimits() {
        RiskVerdict v = guardian.check(spread(DecisionType.ENTER, 5), flat(), KillSwitchState.ACTIVE, NOW);
        assertThat(v.status()).isEqualTo(RiskVerdict.Status.APPROVED);
        assertThat(v.approvedQuantity()).isEqualTo(5);
        assertThat(v.policyVersion()).isEqualTo(RiskPolicy.DEFAULT_VERSION);
    }

    @Test
    void resizesToPerPositionLimit() {
        // 2% of $100,000 is $2,000, which fits 6 units of $300 worst-case loss.
        RiskVerdict v = guardian.check(spread(DecisionType.ENTER, 10), flat(), KillSwitchState.ACTIVE, NOW);
        assertThat(v.status()).isEqualTo(RiskVerdict.Status.RESIZED);
        assertThat(v.approvedQuantity()).isEqualTo(6);
        assertThat(v.reasons()).anyMatch(r -> r.contains("worst-case loss per position"));
    }

    @Test
    void underlyingExposureCountsExistingPositions() {
        // 5% of $100,000 is $5,000; $4,400 already at risk in XYZ leaves room for 2 units.
        RiskState state = state(List.of(exposure("XYZ", "4400", "0")), "100000", "100000", "0", "100000", "0");
        RiskVerdict v = guardian.check(addTo("P1", 5), state, KillSwitchState.ACTIVE, NOW);
        assertThat(v.approvedQuantity()).isEqualTo(2);
        assertThat(v.reasons()).anyMatch(r -> r.contains("worst-case loss in XYZ"));
    }

    @Test
    void sizingUsesCurrentEquityIncludingLosses() {
        RiskState down = state(List.of(), "60000", "65000", "0", "60000", "0");
        // 2% of $60,000 is $1,200: 4 units.
        assertThat(guardian.check(spread(DecisionType.ENTER, 10), down, KillSwitchState.ACTIVE, NOW)
                .approvedQuantity()).isEqualTo(4);
    }

    @Test
    void cashReserveCollateralAndPendingOrdersLimitSize() {
        RiskState tight = new RiskState(NOW, new BigDecimal("100000"), new BigDecimal("100000"), BigDecimal.ZERO,
                new BigDecimal("30000"), new BigDecimal("5000"), new BigDecimal("4400"), new BigDecimal("80000"),
                List.of(), true);
        // Free cash 30,000 - 5,000 - 4,400 = 20,600, less the 20,000 reserve leaves 600: 2 units.
        RiskVerdict v = guardian.check(spread(DecisionType.ENTER, 5), tight, KillSwitchState.ACTIVE, NOW);
        assertThat(v.approvedQuantity()).isEqualTo(2);
        assertThat(v.reasons()).anyMatch(r -> r.contains("reserve"));
    }

    @Test
    void optionsBuyingPowerIsNotEquityMargin() {
        RiskState lowPower = new RiskState(NOW, new BigDecimal("100000"), new BigDecimal("100000"), BigDecimal.ZERO,
                new BigDecimal("100000"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("20900"), List.of(), true);
        // Buying power 20,900 less the 20,000 reserve: 3 units, though settled cash is far higher.
        assertThat(guardian.check(spread(DecisionType.ENTER, 5), lowPower, KillSwitchState.ACTIVE, NOW)
                .approvedQuantity()).isEqualTo(3);
    }

    @Test
    void deltaLimitBlocksMoreButAllowsHedging() {
        RiskState longDelta = state(List.of(exposure("ABC", "100", "490")), "100000", "100000", "0", "100000", "0");
        RiskVerdict more = guardian.check(spread(DecisionType.ENTER, 5), longDelta, KillSwitchState.ACTIVE, NOW);
        assertThat(more.status()).isEqualTo(RiskVerdict.Status.REJECTED);
        assertThat(more.reasons()).anyMatch(r -> r.contains("net delta"));

        TradeProposal hedge = new TradeProposal(DecisionType.ENTER, "XYZ", "Tech", "megacap", 5,
                new BigDecimal("300"), new BigDecimal("300"), new BigDecimal("-20"), BigDecimal.ZERO,
                new BigDecimal("250"), true, true);
        assertThat(guardian.check(hedge, longDelta, KillSwitchState.ACTIVE, NOW).approvedQuantity()).isEqualTo(5);
    }

    @Test
    void staleUnknownOrUnreconciledStateRejectsEverything() {
        RiskState stale = new RiskState(NOW.minusSeconds(600), new BigDecimal("100000"), new BigDecimal("100000"),
                BigDecimal.ZERO, new BigDecimal("100000"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("100000"),
                List.of(), true);
        assertThat(guardian.check(spread(DecisionType.EXIT, 1), stale, KillSwitchState.ACTIVE, NOW).reasons())
                .anyMatch(r -> r.contains("older than"));
        assertThat(guardian.check(spread(DecisionType.ENTER, 1), null, KillSwitchState.ACTIVE, NOW).status())
                .isEqualTo(RiskVerdict.Status.REJECTED);
        RiskState unreconciled = new RiskState(NOW, new BigDecimal("100000"), new BigDecimal("100000"),
                BigDecimal.ZERO, new BigDecimal("100000"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("100000"),
                List.of(), false);
        assertThat(guardian.check(spread(DecisionType.ENTER, 1), unreconciled, KillSwitchState.ACTIVE, NOW).reasons())
                .anyMatch(r -> r.contains("not reconciled"));
    }

    @Test
    void haltAllowsOnlyExitsAndRecoveryHalvesSize() {
        assertThat(guardian.check(spread(DecisionType.ENTER, 2), flat(), KillSwitchState.HALTED, NOW).status())
                .isEqualTo(RiskVerdict.Status.REJECTED);
        assertThat(guardian.check(spread(DecisionType.EXIT, 2), flat(), KillSwitchState.HALTED, NOW).status())
                .isEqualTo(RiskVerdict.Status.APPROVED);
        RiskVerdict recovering = guardian.check(spread(DecisionType.ENTER, 4), flat(), KillSwitchState.RECOVERY, NOW);
        assertThat(recovering.approvedQuantity()).isEqualTo(2);
        assertThat(recovering.reasons()).anyMatch(r -> r.contains("recovery"));
    }

    @Test
    void drawdownAndDailyLossStopNewRisk() {
        RiskState drawdown = state(List.of(), "84000", "100000", "0", "84000", "0");
        assertThat(guardian.check(spread(DecisionType.ENTER, 1), drawdown, KillSwitchState.ACTIVE, NOW).reasons())
                .anyMatch(r -> r.startsWith("Drawdown"));
        RiskState badDay = state(List.of(), "97000", "100000", "-3000", "97000", "0");
        assertThat(guardian.check(spread(DecisionType.ENTER, 1), badDay, KillSwitchState.ACTIVE, NOW).reasons())
                .anyMatch(r -> r.startsWith("Today's loss"));
        assertThat(guardian.check(spread(DecisionType.REDUCE, 1), badDay, KillSwitchState.ACTIVE, NOW).approved())
                .isTrue();
    }

    @Test
    void ineligibleUnboundedAndIlliquidAreRejected() {
        TradeProposal naked = new TradeProposal(DecisionType.ENTER, "XYZ", null, null, 1, null,
                new BigDecimal("2000"), new BigDecimal("-30"), new BigDecimal("-10"), new BigDecimal("900"), false,
                false);
        RiskVerdict v = guardian.check(naked, flat(), KillSwitchState.ACTIVE, NOW);
        assertThat(v.reasons()).contains("Strategy is not eligible for execution", "Loss is unbounded",
                "Fails liquidity checks");
    }

    @Test
    void openPositionCountLimitsEntriesNotAdds() {
        List<Exposure> ten = java.util.stream.IntStream.range(0, 10)
                .mapToObj(i -> exposure("S" + i, "10", "0")).toList();
        RiskState full = state(ten, "100000", "100000", "0", "100000", "0");
        assertThat(guardian.check(spread(DecisionType.ENTER, 1), full, KillSwitchState.ACTIVE, NOW).approved())
                .isFalse();
        assertThat(guardian.check(addTo("S0", 1), full, KillSwitchState.ACTIVE, NOW).approved()).isTrue();
    }

    @Test
    void additionCountsTheTargetPositionsExistingRisk() {
        // 2% of $100,000 is $2,000 per position. $1,500 already at risk leaves room for one $300 unit.
        Exposure held = new Exposure("XYZ", "Tech", "megacap", new BigDecimal("1500"), BigDecimal.ZERO,
                BigDecimal.ZERO, new BigDecimal("1500"), "P1");
        RiskState state = state(List.of(held), "100000", "100000", "0", "100000", "0");
        RiskVerdict v = guardian.check(addTo("P1", 6), state, KillSwitchState.ACTIVE, NOW);
        assertThat(v.approvedQuantity()).isEqualTo(1);
        assertThat(v.reasons()).anyMatch(r -> r.contains("worst-case loss per position"));
        // Adding to a different position does not count P1's risk against the per-position limit.
        assertThat(guardian.check(addTo("P2", 6), state, KillSwitchState.ACTIVE, NOW).approvedQuantity())
                .isEqualTo(6);
    }

    @Test
    void additionMustNameItsPosition() {
        RiskVerdict v = guardian.check(spread(DecisionType.ADD, 1), flat(), KillSwitchState.ACTIVE, NOW);
        assertThat(v.approved()).isFalse();
        assertThat(v.reasons()).contains("An addition must name the position it adds to");
    }

    @Test
    void exitsAreAllowedWithNoEquityLeft() {
        RiskState broke = state(List.of(exposure("XYZ", "300", "20")), "0", "100000", "-2000", "0", "0");
        assertThat(guardian.check(spread(DecisionType.EXIT, 1), broke, KillSwitchState.HALTED, NOW).approved())
                .isTrue();
        RiskVerdict entry = guardian.check(spread(DecisionType.ENTER, 1), broke, KillSwitchState.ACTIVE, NOW);
        assertThat(entry.approved()).isFalse();
        assertThat(entry.reasons()).contains("Equity is not positive");
    }

    @Test
    void recoveryHalvesTheSizeTheLimitsAllow() {
        // Normally 12 units are cut to 6 by the per-position limit; recovery then halves that to 3.
        RiskVerdict v = guardian.check(spread(DecisionType.ENTER, 12), flat(), KillSwitchState.RECOVERY, NOW);
        assertThat(v.approvedQuantity()).isEqualTo(3);
        assertThat(v.reasons()).anyMatch(r -> r.contains("recovery"));
    }

    @Test
    void isDeterministic() {
        RiskVerdict a = guardian.check(spread(DecisionType.ENTER, 10), flat(), KillSwitchState.ACTIVE, NOW);
        RiskVerdict b = guardian.check(spread(DecisionType.ENTER, 10), flat(), KillSwitchState.ACTIVE, NOW);
        assertThat(a).isEqualTo(b);
    }

    @Test
    void killSwitchTransitionsRequireRecoveryStep() {
        assertThat(KillSwitchState.ACTIVE.canTransitionTo(KillSwitchState.HALTED)).isTrue();
        assertThat(KillSwitchState.HALTED.canTransitionTo(KillSwitchState.ACTIVE)).isFalse();
        assertThat(KillSwitchState.HALTED.canTransitionTo(KillSwitchState.RECOVERY)).isTrue();
        assertThat(KillSwitchState.RECOVERY.canTransitionTo(KillSwitchState.ACTIVE)).isTrue();
        assertThat(KillSwitchState.RECOVERY.canTransitionTo(KillSwitchState.HALTED)).isTrue();
    }
}
