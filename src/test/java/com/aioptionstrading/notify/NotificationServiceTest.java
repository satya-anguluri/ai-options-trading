package com.aioptionstrading.notify;

import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.broker.BrokerFill;
import com.aioptionstrading.common.MarketTime;
import com.aioptionstrading.paper.InMemoryLedgerStore;
import com.aioptionstrading.paper.LedgerEntry;
import com.aioptionstrading.paper.PerformanceLedger;
import com.aioptionstrading.paper.TickReport;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class NotificationServiceTest {

    static final Instant NOW = Instant.parse("2026-12-14T16:00:00Z");
    static final String SPY = "SPY270115C00600000";

    @Autowired
    NotificationRepository repository;

    final AtomicBoolean down = new AtomicBoolean();
    final List<String> delivered = new ArrayList<>();
    final NotificationChannel channel = new NotificationChannel() {
        @Override
        public String name() {
            return "test";
        }

        @Override
        public void deliver(Notification n) {
            if (down.get()) {
                throw new IllegalStateException("channel down");
            }
            delivered.add(n.getTitle());
        }
    };

    NotificationService service() {
        return new NotificationService(repository, channel, 2, Clock.fixed(NOW, MarketTime.ZONE));
    }

    @Test
    void raisesEachEventOnceAndKeepsDeliveryStatus() {
        NotificationService s = service();
        Notification first = s.thesisInvalidated("p5k", "spy-1", "Flow reversed");
        Notification again = s.thesisInvalidated("p5k", "spy-1", "Flow reversed");
        assertThat(again.getId()).isEqualTo(first.getId());

        down.set(true);
        assertThat(s.deliverPending()).isZero();
        assertThat(repository.findById(first.getId())).get().satisfies(n -> {
            assertThat(n.getStatus()).isEqualTo(DeliveryStatus.PENDING);
            assertThat(n.getAttempts()).isEqualTo(1);
            assertThat(n.getLastError()).contains("channel down");
        });
        s.deliverPending();
        assertThat(repository.findById(first.getId()).orElseThrow().getStatus()).isEqualTo(DeliveryStatus.FAILED);

        down.set(false);
        s.raise("p5k", NotificationType.RISK_BREACH, "x", "Daily loss limit reached", "Entries paused");
        assertThat(s.deliverPending()).isEqualTo(1);
        assertThat(delivered).containsExactly("Daily loss limit reached");
        assertThat(s.forPortfolio("p15k")).isEmpty();
    }

    @Test
    void paperNotifierCoversTheTradeLifecycleOnce() {
        InMemoryLedgerStore store = new InMemoryLedgerStore();
        fill(store, "f1", LedgerEntry.Kind.BUY, 4, "1.00");
        fill(store, "f2", LedgerEntry.Kind.BUY, 2, "1.00");
        fill(store, "f3", LedgerEntry.Kind.SELL, 3, "2.10");
        fill(store, "f4", LedgerEntry.Kind.SELL, 3, "2.50");
        PerformanceLedger ledger = new PerformanceLedger("p5k", new BigDecimal("5000"), store);
        NotificationService s = service();
        PaperNotifier notifier = new PaperNotifier(s);

        notifier.fromLedger(ledger);
        notifier.fromLedger(ledger);
        TickReport outage = new TickReport("p5k", NOW, TickReport.Status.OUTAGE, List.of(), List.of("timeout"), null);
        notifier.fromTick(outage);
        notifier.fromTick(outage);

        assertThat(s.forPortfolio("p5k")).extracting(Notification::getType).containsExactly(
                NotificationType.OUTAGE, NotificationType.EXIT, NotificationType.CAPITAL_RECOVERED,
                NotificationType.PARTIAL_EXIT, NotificationType.ADDITION, NotificationType.ENTRY);
    }

    @Test
    void capitalIsRecoveredOnlyOnceCommissionsAreCoveredToo() {
        InMemoryLedgerStore store = new InMemoryLedgerStore();
        PerformanceLedger ledger = new PerformanceLedger("p5k", new BigDecimal("5000"), store);
        BigDecimal commission = new BigDecimal("0.65");
        ledger.recordFill(new BrokerFill("f1", "o1", SPY, "buy", 6, new BigDecimal("0.80"), 6, 0, false, NOW),
                commission);
        ledger.recordFill(new BrokerFill("f2", "o2", SPY, "sell", 3, new BigDecimal("1.60"), 3, 0, false,
                NOW.plusSeconds(60)), commission);
        NotificationService s = service();
        PaperNotifier notifier = new PaperNotifier(s);

        notifier.fromLedger(ledger); // 478.05 back of 483.90 paid
        assertThat(s.forPortfolio("p5k")).extracting(Notification::getType)
                .doesNotContain(NotificationType.CAPITAL_RECOVERED);

        ledger.recordFill(new BrokerFill("f3", "o3", SPY, "sell", 1, new BigDecimal("1.60"), 1, 0, false,
                NOW.plusSeconds(120)), commission);
        notifier.fromLedger(ledger);
        assertThat(s.forPortfolio("p5k")).filteredOn(n -> n.getType() == NotificationType.CAPITAL_RECOVERED)
                .singleElement().satisfies(n -> assertThat(n.getBody()).contains("483.90"));
    }

    @Test
    void longKeysAreStoredTheSameWayTheyAreLookedUp() {
        NotificationService s = service();
        String prefix = "thesis:" + "x".repeat(130);
        Notification a = s.raise("p5k", NotificationType.THESIS_INVALIDATED, prefix + "-a", "A", "a");
        Notification again = s.raise("p5k", NotificationType.THESIS_INVALIDATED, prefix + "-a", "A", "a");
        Notification b = s.raise("p5k", NotificationType.THESIS_INVALIDATED, prefix + "-b", "B", "b");

        assertThat(again.getId()).isEqualTo(a.getId());
        assertThat(b.getId()).isNotEqualTo(a.getId());
        assertThat(a.getDedupKey()).hasSizeLessThanOrEqualTo(120);
    }

    @Test
    void aDuplicateInsertLeavesTheCallersTransactionUsable() {
        repository.insertIfAbsent("p5k", "OUTAGE", "outage:race", "First", "first", NOW);
        repository.insertIfAbsent("p5k", "OUTAGE", "outage:race", "Second", "second", NOW);
        Notification kept = service().raise("p5k", NotificationType.OUTAGE, "outage:race", "Third", "third");

        assertThat(kept.getTitle()).isEqualTo("First");
        assertThat(repository.findByPortfolioOrderByIdDesc("p5k")).singleElement()
                .satisfies(n -> assertThat(n.getDedupKey()).isEqualTo("outage:race"));
    }

    @Test
    void aRiskRejectionRaisesOneRiskNotificationADay() {
        NotificationService s = service();
        PaperNotifier notifier = new PaperNotifier(s);
        TickReport tick = new TickReport("p5k", NOW, TickReport.Status.NO_TRADE, List.of(), List.of(),
                new BigDecimal("4000"), List.of("Today's loss 3.0% has reached the 3.0% limit"));

        notifier.fromTick(tick);
        notifier.fromTick(tick);

        assertThat(s.forPortfolio("p5k")).singleElement().satisfies(n -> {
            assertThat(n.getType()).isEqualTo(NotificationType.RISK_BREACH);
            assertThat(n.getBody()).contains("Today's loss");
        });
    }

    private static void fill(InMemoryLedgerStore store, String ref, LedgerEntry.Kind kind, int qty, String price) {
        BigDecimal gross = new BigDecimal(price).multiply(BigDecimal.valueOf(qty * 100L));
        store.append(new LedgerEntry("p5k", NOW, kind, ref, SPY, qty, new BigDecimal(price),
                kind == LedgerEntry.Kind.BUY ? gross.negate() : gross, null));
    }
}
