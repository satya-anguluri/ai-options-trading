package com.aioptionstrading.account;

import com.aioptionstrading.common.NotFoundException;
import com.aioptionstrading.config.TradingEnvironmentGuard;
import java.time.Clock;
import java.util.Currency;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {

    private final AccountRepository accounts;
    private final TradingEnvironmentGuard guard;
    private final Clock clock;

    public AccountService(AccountRepository accounts, TradingEnvironmentGuard guard, Clock clock) {
        this.accounts = accounts;
        this.guard = guard;
        this.clock = clock;
    }

    /**
     * Opens an account. A runtime only opens accounts of its own trading mode, so a paper
     * deployment can never create a live account.
     */
    @Transactional
    public Account open(String name, AccountOwnerType ownerType, TradingMode requestedMode, Currency currency) {
        TradingMode mode = requestedMode == null ? guard.runtimeMode() : requestedMode;
        guard.requireRuntimeMode(mode);
        return accounts.save(new Account(name, ownerType, mode, currency, clock.instant()));
    }

    /** Loads an account that this runtime may act on. */
    @Transactional(readOnly = true)
    public Account require(long accountId) {
        Account account = accounts.findById(accountId)
                .orElseThrow(() -> new NotFoundException("Account " + accountId + " not found"));
        guard.requireRuntimeMode(account.getTradingMode());
        return account;
    }

    /**
     * Like {@link #require}, and also locks the account row until the caller's transaction ends,
     * so changes that read and then write per-account state happen one at a time.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Account lock(long accountId) {
        Account account = accounts.findForUpdate(accountId)
                .orElseThrow(() -> new NotFoundException("Account " + accountId + " not found"));
        guard.requireRuntimeMode(account.getTradingMode());
        return account;
    }
}
