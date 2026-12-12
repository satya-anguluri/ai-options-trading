package com.aioptionstrading.account;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountRepository extends JpaRepository<Account, Long> {

    /** Loads the account and holds a row lock until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Account a where a.id = :id")
    Optional<Account> findForUpdate(@Param("id") Long id);

    /** The oldest account with this name and mode, used to find the paper portfolios' own accounts. */
    Optional<Account> findFirstByNameAndTradingModeOrderByIdAsc(String name, TradingMode tradingMode);
}
