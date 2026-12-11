package com.aioptionstrading.portfolio;

import com.aioptionstrading.account.Account;
import com.aioptionstrading.account.AccountService;
import com.aioptionstrading.common.MarketTime;
import com.aioptionstrading.common.Money;
import com.aioptionstrading.order.TradeOrder;
import com.aioptionstrading.order.TradeOrderRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Currency;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read side of an account's portfolio. Every query is scoped by the account id, after the
 * account is checked to exist and to match this runtime's trading mode.
 */
@Service
@Transactional(readOnly = true)
public class PortfolioQueryService {

    private final AccountService accounts;
    private final PositionRepository positions;
    private final TradeOrderRepository orders;
    private final CashLedgerRepository cash;
    private final Clock clock;

    public PortfolioQueryService(AccountService accounts, PositionRepository positions, TradeOrderRepository orders,
            CashLedgerRepository cash, Clock clock) {
        this.accounts = accounts;
        this.positions = positions;
        this.orders = orders;
        this.cash = cash;
        this.clock = clock;
    }

    public List<Position> positions(long accountId) {
        accounts.require(accountId);
        return positions.findByAccountIdOrderByIdAsc(accountId);
    }

    public List<TradeOrder> orders(long accountId) {
        accounts.require(accountId);
        return orders.findByAccountIdOrderByCreatedAtDesc(accountId);
    }

    public CashBalance cash(long accountId) {
        Account account = accounts.require(accountId);
        Currency currency = account.getBaseCurrency();
        LocalDate today = MarketTime.today(clock);
        Money total = Money.of(cash.totalBalance(accountId, currency.getCurrencyCode()), currency);
        Money settled = Money.of(cash.settledBalance(accountId, currency.getCurrencyCode(), today), currency);
        return new CashBalance(today, total, settled);
    }
}
