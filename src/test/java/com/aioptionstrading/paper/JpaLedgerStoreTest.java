package com.aioptionstrading.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class JpaLedgerStoreTest {

    @Autowired
    JpaLedgerStore store;

    @Test
    void keepsEachEntryOnceAndInOrder() {
        Instant at = Instant.parse("2026-12-14T15:00:00Z");
        LedgerEntry buy = new LedgerEntry("p5k", at, LedgerEntry.Kind.BUY, "fill-1", "SPY270115C00600000", 2,
                new BigDecimal("0.80"), new BigDecimal("-160"), null);
        assertThat(store.append(buy)).isTrue();
        assertThat(store.append(buy)).isFalse();
        assertThat(store.append(new LedgerEntry("p15k", at, LedgerEntry.Kind.BUY, "fill-1", "SPY270115C00600000", 2,
                new BigDecimal("0.80"), new BigDecimal("-160"), null))).isTrue();
        store.append(new LedgerEntry("p5k", at.plusSeconds(60), LedgerEntry.Kind.EQUITY, "t2", null, 0, null,
                new BigDecimal("4998.70"), null));

        assertThat(store.entries("p5k")).extracting(LedgerEntry::kind)
                .containsExactly(LedgerEntry.Kind.BUY, LedgerEntry.Kind.EQUITY);
        assertThat(store.entries("p5k").get(0)).isEqualTo(buy);

        PerformanceLedger ledger = new PerformanceLedger("p5k", new BigDecimal("5000"), store);
        assertThat(ledger.openQuantities()).containsEntry("SPY270115C00600000", 2L);
        assertThat(ledger.summary().equity()).isEqualByComparingTo("4998.70");
    }
}
