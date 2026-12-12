package com.aioptionstrading.portfolio;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CashLedgerRepository extends JpaRepository<CashLedgerEntry, Long> {

    @Query("select coalesce(sum(e.amount), 0) from CashLedgerEntry e "
            + "where e.accountId = :accountId and e.currency = :currency")
    BigDecimal totalBalance(@Param("accountId") Long accountId, @Param("currency") String currency);

    @Query("select coalesce(sum(e.amount), 0) from CashLedgerEntry e "
            + "where e.accountId = :accountId and e.currency = :currency and e.settlesOn <= :asOf")
    BigDecimal settledBalance(@Param("accountId") Long accountId, @Param("currency") String currency,
            @Param("asOf") LocalDate asOf);

    @Query("select coalesce(sum(e.amount), 0) from CashLedgerEntry e "
            + "where e.accountId = :accountId and e.currency = :currency and e.type = :type")
    BigDecimal sumOfType(@Param("accountId") Long accountId, @Param("currency") String currency,
            @Param("type") CashEntryType type);
}
