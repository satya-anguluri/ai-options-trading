package com.aioptionstrading.recovery;

import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.account.Account;
import com.aioptionstrading.account.AccountOwnerType;
import com.aioptionstrading.account.AccountService;
import com.aioptionstrading.common.Money;
import com.aioptionstrading.portfolio.CashEntryType;
import com.aioptionstrading.portfolio.CashLedgerEntry;
import com.aioptionstrading.portfolio.CashLedgerRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class WithdrawalServiceTest {

    @Autowired AccountService accounts;
    @Autowired CashLedgerRepository ledger;
    @Autowired WithdrawalService withdrawals;

    @Test
    void readsContributionsAndSettledCashFromTheLedgerWithoutWritingAnything() {
        Account a = accounts.open("recovery", AccountOwnerType.INDIVIDUAL, null, Money.USD);
        LocalDate today = LocalDate.of(2027, 3, 1);
        Instant now = Instant.parse("2027-03-01T15:00:00Z");
        ledger.save(new CashLedgerEntry(a.getId(), CashEntryType.DEPOSIT, Money.usd("10000"), today, now, now));
        ledger.save(new CashLedgerEntry(a.getId(), CashEntryType.WITHDRAWAL, Money.usd("-1000"), today, now, now));
        ledger.save(new CashLedgerEntry(a.getId(), CashEntryType.TRADE, Money.usd("2500"), today, now, now));
        ledger.save(new CashLedgerEntry(a.getId(), CashEntryType.TRADE, Money.usd("800"), today.plusDays(1), now, now));
        long before = ledger.count();

        // Gains of 3,300 cover the 1,000 withdrawn, so it counts as profit and principal stays 10,000.
        assertThat(withdrawals.principal(a.getId(), new BigDecimal("12300"))).isEqualByComparingTo("10000");
        WithdrawalProposal p = withdrawals.propose(a.getId(), today, WithdrawalService.Claims.none(),
                new BigDecimal("12300"), WithdrawalPolicy.defaults());

        assertThat(p.free()).isEqualByComparingTo("11500");
        assertThat(p.withdraw()).isEqualByComparingTo("2300");
        assertThat(p.returnOfCapital()).isZero();
        assertThat(ledger.count()).isEqualTo(before);
    }

    @Test
    void aProfitPayoutIsNotOfferedAgain() {
        Account a = accounts.open("recovery-repeat", AccountOwnerType.INDIVIDUAL, null, Money.USD);
        LocalDate today = LocalDate.of(2027, 3, 1);
        Instant now = Instant.parse("2027-03-01T15:00:00Z");
        ledger.save(new CashLedgerEntry(a.getId(), CashEntryType.DEPOSIT, Money.usd("10000"), today, now, now));
        ledger.save(new CashLedgerEntry(a.getId(), CashEntryType.TRADE, Money.usd("2000"), today, now, now));
        ledger.save(new CashLedgerEntry(a.getId(), CashEntryType.WITHDRAWAL, Money.usd("-2000"), today, now, now));

        BigDecimal equity = new BigDecimal("10000");
        assertThat(withdrawals.principal(a.getId(), equity)).isEqualByComparingTo("10000");
        WithdrawalProposal p = withdrawals.propose(a.getId(), today, WithdrawalService.Claims.none(), equity,
                WithdrawalPolicy.defaults());
        assertThat(p.withdraw()).isZero();
    }
}
