package com.aioptionstrading.recovery;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Splits an account's free cash between reinvesting and withdrawing. This is account level and
 * separate from recovering one position's outlay: a position can have its outlay back while the
 * account as a whole has no profit, and the planner only looks at the account.
 */
public final class WithdrawalPlanner {

    private final WithdrawalPolicy policy;

    public WithdrawalPlanner(WithdrawalPolicy policy) {
        this.policy = Objects.requireNonNull(policy, "policy");
    }

    public WithdrawalProposal plan(CashPosition cash) {
        List<String> reasons = new ArrayList<>();
        BigDecimal free = cash.free();
        BigDecimal profit = cash.profit();
        BigDecimal wanted = free.multiply(policy.withdrawShare()).setScale(2, RoundingMode.DOWN);
        if (policy.profitOnly() && wanted.compareTo(profit) > 0) {
            wanted = profit.setScale(2, RoundingMode.DOWN);
            reasons.add("Capped at profit of " + money(profit) + " so contributed capital stays in");
        }
        if (free.signum() == 0) {
            reasons.add("No settled cash is free after collateral, pending orders, reserve and obligations");
            wanted = BigDecimal.ZERO;
        } else if (wanted.compareTo(policy.minimumWithdrawal()) < 0) {
            if (wanted.signum() > 0) {
                reasons.add(money(wanted) + " is under the " + money(policy.minimumWithdrawal()) + " minimum");
            }
            wanted = BigDecimal.ZERO;
        }
        BigDecimal fromProfit = wanted.min(profit);
        BigDecimal returned = wanted.subtract(fromProfit);
        if (wanted.signum() > 0) {
            reasons.add("Proposing " + money(wanted) + " of " + money(free) + " free cash: " + money(fromProfit)
                    + " profit and " + money(returned) + " return of capital");
        }
        return new WithdrawalProposal(free, wanted, fromProfit, returned, free.subtract(wanted), reasons,
                policy.version());
    }

    private static String money(BigDecimal value) {
        return "$" + value.setScale(2, RoundingMode.HALF_EVEN).toPlainString();
    }
}
