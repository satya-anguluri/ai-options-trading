package com.aioptionstrading.paper;

import static com.aioptionstrading.paper.PaperHarness.CHRISTMAS;
import static com.aioptionstrading.paper.PaperHarness.MONDAY;
import static com.aioptionstrading.paper.PaperHarness.SPY_CALL;
import static com.aioptionstrading.paper.PaperHarness.at;
import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.broker.BrokerFill;
import com.aioptionstrading.broker.OptionEvent;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PerformanceLedgerTest {

    private final PerformanceLedger ledger = new PerformanceLedger("p5k", new BigDecimal("5000"),
            new InMemoryLedgerStore());

    private static BrokerFill fill(String id, String side, int qty, String price, Instant at) {
        return new BrokerFill(id, "o-" + id, SPY_CALL.compact(), side, qty, new BigDecimal(price), qty, 0, false, at);
    }

    @Test
    void tradesAreReplayedInTheOrderTheyHappenedNotTheOrderTheyWereCollected() {
        Instant t1 = at(MONDAY, 10, 0);
        Instant t2 = at(MONDAY, 11, 0);
        Instant t3 = at(MONDAY, 12, 0);
        ledger.recordFill(fill("f1", "buy", 2, "1.00", t1), BigDecimal.ZERO);
        ledger.recordFill(fill("f3", "buy", 1, "1.00", t3), BigDecimal.ZERO); // collected before the sale
        ledger.recordFill(fill("f2", "sell", 2, "1.50", t2), BigDecimal.ZERO);

        assertThat(ledger.summary().closedTrades()).singleElement()
                .satisfies(t -> assertThat(t.pnl()).isEqualByComparingTo("100"));
        assertThat(ledger.openQuantities()).containsExactly(Map.entry(SPY_CALL.compact(), 1L));
    }

    @Test
    void onlyExchangeSessionsCountAsTradingDays() {
        ledger.recordEquity(at(MONDAY.minusDays(2), 10, 0), new BigDecimal("5000")); // Saturday
        ledger.recordEquity(at(MONDAY, 10, 0), new BigDecimal("5000"));
        ledger.recordEquity(at(CHRISTMAS, 10, 0), new BigDecimal("5000")); // a Friday holiday

        assertThat(ledger.summary().tradingDays()).isEqualTo(2);
        PaperSessionCalendar calendar = new PaperSessionCalendar(Set.of(CHRISTMAS), Map.of());
        assertThat(ledger.summary(d -> calendar.tradingDay(d).isPresent()).tradingDays()).isEqualTo(1);
    }

    @Test
    void drawdownIsMeasuredAfterOperatingCosts() {
        ledger.recordEquity(at(MONDAY, 10, 0), new BigDecimal("5000"));
        ledger.recordOperatingCost(MONDAY.plusDays(1), new BigDecimal("100"), at(MONDAY.plusDays(1), 9, 0));
        ledger.recordEquity(at(MONDAY.plusDays(1), 10, 0), new BigDecimal("5000"));

        PerformanceLedger.Summary s = ledger.summary();
        assertThat(s.maxDrawdown()).isEqualByComparingTo("0.02");
        assertThat(s.netAfterCosts()).isEqualByComparingTo("-100");
    }

    @Test
    void aSettlementReportedWithANegativeQuantityStillClosesThePosition() {
        ledger.recordFill(fill("f1", "buy", 2, "1.00", at(MONDAY, 10, 0)), BigDecimal.ZERO);
        ledger.recordSettlement(new OptionEvent("e1", OptionEvent.Type.EXPIRATION, SPY_CALL.expiration(),
                SPY_CALL.compact(), new BigDecimal("-2"), BigDecimal.ZERO, BigDecimal.ZERO, "expired"),
                at(MONDAY.plusDays(40), 17, 0));

        assertThat(ledger.openQuantities()).isEmpty();
        assertThat(ledger.summary().closedTrades()).hasSize(1);
    }

    @Test
    void riskDetailsReadBackAsWritten() {
        ledger.recordRiskInfo(SPY_CALL.compact(), new RiskInfo("SPY", "ETF", null, new BigDecimal("0.5"), null),
                at(MONDAY, 10, 0));
        assertThat(ledger.riskInfo()).containsEntry(SPY_CALL.compact(),
                new RiskInfo("SPY", "ETF", null, new BigDecimal("0.5"), BigDecimal.ZERO));
    }
}
