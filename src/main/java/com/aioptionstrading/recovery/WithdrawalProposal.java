package com.aioptionstrading.recovery;

import java.math.BigDecimal;
import java.util.List;

/**
 * A suggestion for the operator. Nothing here moves money: a withdrawal happens only when a person
 * makes it at the brokerage, and is then recorded in the cash ledger.
 *
 * @param free settled cash nothing else has a claim on
 * @param withdraw proposed withdrawal, possibly zero
 * @param fromProfit the part of {@code withdraw} that is profit
 * @param returnOfCapital the part of {@code withdraw} that gives back the operator's own money
 * @param reinvest free cash left in the account to trade with
 */
public record WithdrawalProposal(BigDecimal free, BigDecimal withdraw, BigDecimal fromProfit,
        BigDecimal returnOfCapital, BigDecimal reinvest, List<String> reasons, String policyVersion) {

    public WithdrawalProposal {
        reasons = List.copyOf(reasons);
    }
}
