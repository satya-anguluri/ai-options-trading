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

    /** Contributed capital: deposits minus withdrawals, from the ledger. */
    @Transactional(readOnly = true)
    public BigDecimal contributed(long accountId) {
        Account account = accounts.require(accountId);
        String ccy = account.getBaseCurrency().getCurrencyCode();
        return ledger.sumOfType(accountId, ccy, CashEntryType.DEPOSIT)
                .add(ledger.sumOfType(accountId, ccy, CashEntryType.WITHDRAWAL));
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
                claims.obligations(), contributed(accountId), equity);
        return new WithdrawalPlanner(policy).plan(cash);
    }

    public record Claims(BigDecimal collateral, BigDecimal pendingOrders, BigDecimal reserve, BigDecimal obligations) {
        public static Claims none() {
            return new Claims(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        }
    }
}
