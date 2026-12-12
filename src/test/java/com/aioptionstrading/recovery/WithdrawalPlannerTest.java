package com.aioptionstrading.recovery;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class WithdrawalPlannerTest {

    static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    static CashPosition cash(String settled, String collateral, String pending, String reserve, String owed,
            String contributed, String equity) {
        return new CashPosition(d(settled), d(collateral), d(pending), d(reserve), d(owed), d(contributed), d(equity));
    }

    @Test
    void freeCashLeavesOutEveryClaim() {
        CashPosition c = cash("20000", "5000", "1000", "2000", "500", "15000", "24000");
        assertThat(c.free()).isEqualByComparingTo("11500");
        assertThat(c.profit()).isEqualByComparingTo("9000");
    }

    @Test
    void splitsFreeCashAndKeepsCapitalIn() {
        WithdrawalProposal p = new WithdrawalPlanner(WithdrawalPolicy.defaults())
                .plan(cash("20000", "5000", "1000", "2000", "500", "15000", "24000"));

        assertThat(p.withdraw()).isEqualByComparingTo("5750");
        assertThat(p.fromProfit()).isEqualByComparingTo("5750");
        assertThat(p.returnOfCapital()).isZero();
        assertThat(p.reinvest()).isEqualByComparingTo("5750");
    }

    @Test
    void profitOnlyCapsTheWithdrawalAtProfit() {
        WithdrawalProposal p = new WithdrawalPlanner(WithdrawalPolicy.defaults())
                .plan(cash("20000", "0", "0", "0", "0", "18000", "19000"));

        assertThat(p.withdraw()).isEqualByComparingTo("1000");
        assertThat(p.returnOfCapital()).isZero();
        assertThat(p.reasons()).anyMatch(r -> r.contains("contributed capital stays in"));
    }

    @Test
    void canReturnCapitalWhenThePolicyAllows() {
        WithdrawalPolicy policy = new WithdrawalPolicy("t", d("0.5"), false, d("0"));
        WithdrawalProposal p = new WithdrawalPlanner(policy).plan(cash("20000", "0", "0", "0", "0", "18000", "19000"));

        assertThat(p.withdraw()).isEqualByComparingTo("10000");
        assertThat(p.fromProfit()).isEqualByComparingTo("1000");
        assertThat(p.returnOfCapital()).isEqualByComparingTo("9000");
    }

    @Test
    void proposesNothingAtALoss() {
        WithdrawalProposal p = new WithdrawalPlanner(WithdrawalPolicy.defaults())
                .plan(cash("9000", "0", "0", "0", "0", "10000", "9000"));
        assertThat(p.withdraw()).isZero();
        assertThat(p.reinvest()).isEqualByComparingTo("9000");
    }

    @Test
    void proposesNothingWhenClaimsTakeEverything() {
        WithdrawalProposal p = new WithdrawalPlanner(WithdrawalPolicy.defaults())
                .plan(cash("5000", "6000", "0", "0", "0", "1000", "8000"));
        assertThat(p.free()).isZero();
        assertThat(p.withdraw()).isZero();
        assertThat(p.reasons()).anyMatch(r -> r.contains("No settled cash is free"));
    }

    @Test
    void skipsAmountsUnderTheMinimum() {
        WithdrawalProposal p = new WithdrawalPlanner(WithdrawalPolicy.defaults())
                .plan(cash("10000", "0", "0", "0", "0", "10000", "10050"));
        assertThat(p.withdraw()).isZero();
        assertThat(p.reasons()).anyMatch(r -> r.contains("under the $100.00 minimum"));
    }
}
