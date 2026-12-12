package com.aioptionstrading.recovery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.market.OccSymbol;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class RecoveryPlannerTest {

    static final LocalDate OPENED = LocalDate.of(2027, 1, 4);
    static final OccSymbol CALL = OccSymbol.parse("AAPL  270319C00200000");
    static final OccSymbol SHORT_CALL = OccSymbol.parse("AAPL  270319C00220000");
    static final RecoveryPlanner PLANNER = new RecoveryPlanner(RecoveryPolicy.defaults());

    static final List<PositionLeg> CALLS = List.of(new PositionLeg(CALL, 1));
    static final List<PositionLeg> SPREAD = List.of(new PositionLeg(CALL, 1), new PositionLeg(SHORT_CALL, 1));

    static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    /** Ten long calls bought for $5 each ($500 a contract) plus $6.50 of costs. */
    static RecoveringPosition tenCalls(String closeValue) {
        return new RecoveringPosition("p1", OPENED, 10, d("5006.50"), d("500"), d(closeValue), CALLS, List.of());
    }

    static Sale sale(String gross, String costs, int contracts) {
        return new Sale(Instant.parse("2027-02-01T15:00:00Z"), d(gross), d(costs),
                List.of(new LegFill(CALL, 1, contracts)));
    }

    @Test
    void sellsTheFewestUnitsThatGetTheOutlayBack() {
        RecoveryProposal p = PLANNER.plan(tenCalls("1290"), OPENED.plusDays(20));

        assertThat(p.outcome()).isEqualTo(RecoveryProposal.Outcome.SELL_TO_RECOVER);
        assertThat(p.unitsToSell()).isEqualTo(4);
        assertThat(p.expectedProceeds()).isEqualByComparingTo("5160");
        assertThat(p.recoversOutlay()).isTrue();
        assertThat(p.unitsKept()).isEqualTo(6);
        assertThat(p.residualMaxLoss()).isEqualByComparingTo("3000");
        assertThat(p.objective()).isEqualTo(RecoveryProposal.Objective.ON_TRACK);
    }

    @Test
    void costsCountAgainstProceeds() {
        RecoveringPosition afterSale = tenCalls("1290").sell(sale("5160", "5.20", 4));

        RecoveryStatus s = afterSale.status();
        assertThat(s.realizedProceeds()).isEqualByComparingTo("5154.80");
        assertThat(s.outlayRecovered()).isTrue();
        assertThat(s.remainingBasis()).isEqualByComparingTo("-148.30");
        assertThat(s.remainingUnits()).isEqualTo(6);
        assertThat(s.residualValue()).isEqualByComparingTo("7740");
        assertThat(PLANNER.plan(afterSale, OPENED.plusDays(30)).outcome())
                .isEqualTo(RecoveryProposal.Outcome.ALREADY_RECOVERED);
    }

    @Test
    void feesCanLeaveASaleJustShortOfRecovery() {
        RecoveringPosition afterSale = tenCalls("1290").sell(sale("5006.50", "5.20", 4));

        assertThat(afterSale.status().outlayRecovered()).isFalse();
        assertThat(afterSale.status().remainingBasis()).isEqualByComparingTo("5.20");
        RecoveryProposal next = PLANNER.plan(afterSale, OPENED.plusDays(30));
        assertThat(next.outcome()).isEqualTo(RecoveryProposal.Outcome.SELL_TO_RECOVER);
        assertThat(next.unitsToSell()).isEqualTo(1);
    }

    @Test
    void aSingleUnitCannotBeSplit() {
        RecoveringPosition one = new RecoveringPosition("p", OPENED, 1, d("500"), d("500"), d("2000"), CALLS, List.of());

        RecoveryProposal p = PLANNER.plan(one, OPENED.plusDays(5));
        assertThat(p.outcome()).isEqualTo(RecoveryProposal.Outcome.NOT_FEASIBLE);
        assertThat(p.unitsToSell()).isZero();
        assertThat(p.reasons().get(0)).contains("single unit");
    }

    @Test
    void sellsNothingWhenEvenTheMostAllowedDoesNotRecover() {
        RecoveryProposal p = PLANNER.plan(tenCalls("400"), OPENED.plusDays(5));

        assertThat(p.outcome()).isEqualTo(RecoveryProposal.Outcome.NOT_FEASIBLE);
        assertThat(p.unitsToSell()).isZero();
        assertThat(p.reasons()).anyMatch(r -> r.contains("only $3600.00"));
    }

    @Test
    void canSellForProgressWhenThePolicyAllowsIt() {
        RecoveryPlanner planner = new RecoveryPlanner(new RecoveryPolicy("t", 2, true, 90));

        RecoveryProposal p = planner.plan(tenCalls("400"), OPENED.plusDays(5));
        assertThat(p.outcome()).isEqualTo(RecoveryProposal.Outcome.PARTIAL_PROGRESS);
        assertThat(p.unitsToSell()).isEqualTo(8);
        assertThat(p.recoversOutlay()).isFalse();
        assertThat(p.unitsKept()).isEqualTo(2);
    }

    @Test
    void neverSellsAtAZeroOrNegativeCloseValue() {
        RecoveryProposal p = PLANNER.plan(tenCalls("0"), OPENED.plusDays(5));
        assertThat(p.outcome()).isEqualTo(RecoveryProposal.Outcome.NOT_FEASIBLE);
        assertThat(p.unitsToSell()).isZero();
    }

    @Test
    void theTargetIsReportedButDoesNotChangeTheProposal() {
        RecoveryProposal early = PLANNER.plan(tenCalls("400"), OPENED.plusDays(10));
        RecoveryProposal late = PLANNER.plan(tenCalls("400"), OPENED.plusDays(120));

        assertThat(early.objective()).isEqualTo(RecoveryProposal.Objective.ON_TRACK);
        assertThat(late.objective()).isEqualTo(RecoveryProposal.Objective.BEHIND);
        assertThat(late.unitsToSell()).isEqualTo(early.unitsToSell());
        assertThat(late.outcome()).isEqualTo(early.outcome());
    }

    @Test
    void aSpreadWhoseLegsFilledOutOfProportionClaimsNoRecovery() {
        RecoveringPosition spread = new RecoveringPosition("s", OPENED, 10, d("3000"), d("300"), d("900"), SPREAD, List.of());
        Sale lopsided = new Sale(Instant.parse("2027-02-01T15:00:00Z"), d("3600"), d("5"),
                List.of(new LegFill(CALL, 1, 4), new LegFill(SHORT_CALL, 1, 3)));

        assertThat(lopsided.completeUnits()).isEqualTo(3);
        assertThat(lopsided.unbalanced()).isTrue();
        RecoveringPosition after = spread.sell(lopsided);
        assertThat(after.remainingUnits()).isEqualTo(7);
        assertThat(after.status().outlayRecovered()).isFalse();
        assertThat(after.status().problems()).hasSize(1);
        assertThat(after.status().residualMaxLoss()).isNull();
        assertThat(after.status().residualValue()).isNull();
        RecoveryProposal p = PLANNER.plan(after, OPENED.plusDays(30));
        assertThat(p.outcome()).isEqualTo(RecoveryProposal.Outcome.UNBALANCED);
        assertThat(p.residualMaxLoss()).isNull();
    }

    @Test
    void aMakeupFillThatEvensTheLegsClearsTheImbalance() {
        RecoveringPosition spread = new RecoveringPosition("s", OPENED, 10, d("3000"), d("300"), d("900"), SPREAD,
                List.of());
        Instant t = Instant.parse("2027-02-01T15:00:00Z");
        RecoveringPosition after = spread
                .sell(new Sale(t, d("3600"), d("5"), List.of(new LegFill(CALL, 1, 4), new LegFill(SHORT_CALL, 1, 3))))
                .sell(new Sale(t.plusSeconds(60), d("-10"), d("1"), List.of(new LegFill(SHORT_CALL, 1, 1))));

        assertThat(after.unbalanced()).isFalse();
        assertThat(after.soldUnits()).isEqualTo(4);
        assertThat(after.status().problems()).isEmpty();
        assertThat(after.status().residualMaxLoss()).isEqualByComparingTo("1800");
    }

    @Test
    void aLegLeftOutOfAFillCountsAsUnfilled() {
        RecoveringPosition spread = new RecoveringPosition("s", OPENED, 10, d("3000"), d("300"), d("900"), SPREAD,
                List.of());
        RecoveringPosition after = spread.sell(new Sale(Instant.parse("2027-02-01T15:00:00Z"), d("2000"), d("3"),
                List.of(new LegFill(CALL, 1, 4))));

        assertThat(after.soldUnits()).isZero();
        assertThat(after.unbalanced()).isTrue();
        assertThat(PLANNER.plan(after, OPENED.plusDays(30)).outcome()).isEqualTo(RecoveryProposal.Outcome.UNBALANCED);
        assertThatThrownBy(() -> spread.sell(new Sale(Instant.parse("2027-02-01T15:00:00Z"), d("1"), d("0"),
                List.of(new LegFill(OccSymbol.parse("AAPL  270319P00180000"), 1, 1)))))
                .hasMessageContaining("not a leg");
    }

    @Test
    void aHugeUnitCountIsNotFeasibleRatherThanWrappingAround() {
        RecoveringPosition tiny = new RecoveringPosition("t", OPENED, 10, d("3000"), d("500"), d("0.000001"), CALLS,
                List.of());
        RecoveryProposal p = PLANNER.plan(tiny, OPENED.plusDays(5));
        assertThat(p.outcome()).isEqualTo(RecoveryProposal.Outcome.NOT_FEASIBLE);
        assertThat(p.unitsToSell()).isZero();
    }

    @Test
    void ratioLegsCountWholeUnits() {
        Sale ratio = new Sale(Instant.parse("2027-02-01T15:00:00Z"), d("1000"), d("2"),
                List.of(new LegFill(CALL, 1, 2), new LegFill(SHORT_CALL, 2, 4)));
        assertThat(ratio.completeUnits()).isEqualTo(2);
        assertThat(ratio.unbalanced()).isFalse();
    }

    @Test
    void anUnboundedPositionReportsNoMaxLoss() {
        RecoveringPosition naked = new RecoveringPosition("n", OPENED, 4, d("800"), null, d("600"), CALLS, List.of());
        RecoveryProposal p = PLANNER.plan(naked, OPENED.plusDays(1));
        assertThat(p.unitsToSell()).isEqualTo(2);
        assertThat(p.residualMaxLoss()).isNull();
    }

    @Test
    void rejectsImpossiblePositions() {
        assertThatThrownBy(() -> new RecoveringPosition("c", OPENED, 2, d("-100"), d("1"), d("1"), CALLS, List.of()))
                .hasMessageContaining("debit");
        assertThatThrownBy(() -> tenCalls("100").sell(sale("1", "0", 11)))
                .hasMessageContaining("more units");
        assertThatThrownBy(() -> new RecoveryPolicy("x", 0, false, 90)).hasMessageContaining("at least one unit");
    }
}
