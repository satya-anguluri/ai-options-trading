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

        assertThat(withdrawals.contributed(a.getId())).isEqualByComparingTo("9000");
        WithdrawalProposal p = withdrawals.propose(a.getId(), today, WithdrawalService.Claims.none(),
                new BigDecimal("12300"), WithdrawalPolicy.defaults());

        assertThat(p.free()).isEqualByComparingTo("11500");
        assertThat(p.withdraw()).isEqualByComparingTo("3300");
        assertThat(p.returnOfCapital()).isZero();
        assertThat(ledger.count()).isEqualTo(before);
    }
}
