package com.aioptionstrading.recovery;

import com.aioptionstrading.account.Account;
import com.aioptionstrading.account.AccountService;
import com.aioptionstrading.portfolio.CashEntryType;
import com.aioptionstrading.portfolio.CashLedgerRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Builds a withdrawal proposal from an account's cash ledger. It reads only and never records a
 * withdrawal; a withdrawal enters the ledger when a person has made it.
 */
@Service
public class WithdrawalService {

    private final AccountService accounts;
    private final CashLedgerRepository ledger;

    public WithdrawalService(AccountService accounts, CashLedgerRepository ledger) {
        this.accounts = accounts;
        this.ledger = ledger;
    }

    /**
     * Principal still in the account. Withdrawals are counted against gains first: only the part of
     * all withdrawals beyond every gain the account has made reduces principal. So a profit payout
     * leaves principal whole and is not counted as profit a second time. This never overstates
     * profit; when a withdrawal really was capital and gains came later, it understates it.
     *
     * @param equity what the account is worth now
     */
    @Transactional(readOnly = true)
    public BigDecimal principal(long accountId, BigDecimal equity) {
        Account account = accounts.require(accountId);
        String ccy = account.getBaseCurrency().getCurrencyCode();
        BigDecimal deposits = ledger.sumOfType(accountId, ccy, CashEntryType.DEPOSIT);
        BigDecimal withdrawn = ledger.sumOfType(accountId, ccy, CashEntryType.WITHDRAWAL).negate();
        BigDecimal gains = equity.add(withdrawn).subtract(deposits).max(BigDecimal.ZERO);
        BigDecimal capitalReturned = withdrawn.subtract(gains).max(BigDecimal.ZERO);
        return deposits.subtract(capitalReturned);
    }

    /**
     * @param claims collateral, pending orders, reserve and obligations come from the caller, which
     *     knows the open positions and orders; settled cash and contributions come from the ledger
     */
    @Transactional(readOnly = true)
    public WithdrawalProposal propose(long accountId, LocalDate asOf, Claims claims, BigDecimal equity,
            WithdrawalPolicy policy) {
        Account account = accounts.require(accountId);
        BigDecimal settled = ledger.settledBalance(accountId, account.getBaseCurrency().getCurrencyCode(), asOf);
        CashPosition cash = new CashPosition(settled, claims.collateral(), claims.pendingOrders(), claims.reserve(),
                claims.obligations(), principal(accountId, equity), equity);
        return new WithdrawalPlanner(policy).plan(cash);
    }

    public record Claims(BigDecimal collateral, BigDecimal pendingOrders, BigDecimal reserve, BigDecimal obligations) {
        public static Claims none() {
            return new Claims(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        }
    }
}
