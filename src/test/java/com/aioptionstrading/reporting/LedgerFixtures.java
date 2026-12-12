package com.aioptionstrading.reporting;

import com.aioptionstrading.common.MarketTime;
import com.aioptionstrading.paper.InMemoryLedgerStore;
import com.aioptionstrading.paper.LedgerEntry;
import com.aioptionstrading.paper.PerformanceLedger;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

/** Hand-written ledgers, so every expected figure can be worked out on paper. */
final class LedgerFixtures {

    static final String SPY = "SPY270115C00600000";
    static final String QQQ = "QQQ270115C00520000";

    final InMemoryLedgerStore store = new InMemoryLedgerStore();
    final PerformanceLedger ledger = new PerformanceLedger("p5k", new BigDecimal("5000"), store);
    private int seq;

    static Instant at(LocalDate day, int hour) {
        return day.atTime(LocalTime.of(hour, 0)).atZone(MarketTime.ZONE).toInstant();
    }

    LedgerFixtures buy(LocalDate day, String contract, int qty, String price) {
        return fill(day, contract, qty, price, LedgerEntry.Kind.BUY);
    }

    LedgerFixtures sell(LocalDate day, String contract, int qty, String price) {
        return fill(day, contract, qty, price, LedgerEntry.Kind.SELL);
    }

    private LedgerFixtures fill(LocalDate day, String contract, int qty, String price, LedgerEntry.Kind kind) {
        String ref = "f" + (++seq);
        BigDecimal gross = new BigDecimal(price).multiply(BigDecimal.valueOf(qty * 100L));
        Instant at = at(day, 11);
        store.append(new LedgerEntry("p5k", at, LedgerEntry.Kind.COMMISSION, ref, contract, qty,
                new BigDecimal("0.65"), new BigDecimal("0.65").multiply(BigDecimal.valueOf(qty)).negate(), null));
        store.append(new LedgerEntry("p5k", at, kind, ref, contract, qty, new BigDecimal(price),
                kind == LedgerEntry.Kind.BUY ? gross.negate() : gross, null));
        return this;
    }

    LedgerFixtures cost(LocalDate day, String amount) {
        ledger.recordOperatingCost(day, new BigDecimal(amount), at(day, 10));
        return this;
    }

    LedgerFixtures equity(LocalDate day, int hour, String amount) {
        ledger.recordEquity(at(day, hour), new BigDecimal(amount));
        return this;
    }
}
