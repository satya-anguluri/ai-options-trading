package com.aioptionstrading.notify;

import com.aioptionstrading.common.MarketTime;
import com.aioptionstrading.paper.LedgerEntry;
import com.aioptionstrading.paper.PerformanceLedger;
import com.aioptionstrading.paper.TickReport;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Turns a paper portfolio's ledger and tick reports into notifications. Each event has a stable key,
 * such as the fill's id, so running it again after every tick raises each notification once.
 */
public class PaperNotifier {

    private final NotificationService notifications;

    public PaperNotifier(NotificationService notifications) {
        this.notifications = Objects.requireNonNull(notifications, "notifications");
    }

    /**
     * Raises entry, addition, exit and capital-recovered notifications for everything in the ledger.
     * Capital counts as recovered once sales, after their commissions, have returned everything paid for
     * the position, its buy commissions included.
     */
    public void fromLedger(PerformanceLedger ledger) {
        String portfolio = ledger.portfolio();
        Map<String, Position> positions = new HashMap<>();
        List<LedgerEntry> entries = ledger.chronological();
        Set<String> sales = new HashSet<>(); // a commission's ref is its fill's
        entries.stream().filter(e -> e.kind() == LedgerEntry.Kind.SELL).forEach(e -> sales.add(e.ref()));
        for (LedgerEntry e : entries) {
            if (e.contract() == null) {
                continue;
            }
            Position p = positions.computeIfAbsent(e.contract(), c -> new Position());
            switch (e.kind()) {
                case COMMISSION -> {
                    // Recorded just before its fill: a buy's adds to the cost, a sale's comes off the proceeds.
                    if (sales.contains(e.ref())) {
                        p.proceeds = p.proceeds.add(e.amount());
                    } else {
                        p.cost = p.cost.add(e.amount().negate());
                    }
                }
                case BUY, ADOPTED -> {
                    boolean adding = p.quantity > 0;
                    if (!adding) {
                        p.opening = e.ref();
                    }
                    p.quantity += e.quantity();
                    p.cost = p.cost.add(e.amount().negate());
                    if (e.kind() == LedgerEntry.Kind.BUY) {
                        notifications.raise(portfolio, adding ? NotificationType.ADDITION : NotificationType.ENTRY,
                                "fill:" + e.ref(), (adding ? "Added " : "Bought ") + e.quantity() + " " + e.contract(),
                                "Paper " + (adding ? "addition" : "entry") + " at " + plain(e.price()) + " a share, "
                                        + p.quantity + " now held.");
                    }
                }
                case SELL, SETTLEMENT -> {
                    p.quantity -= e.quantity();
                    p.proceeds = p.proceeds.add(e.amount());
                    boolean all = p.quantity <= 0;
                    String what = e.kind() == LedgerEntry.Kind.SETTLEMENT ? "Settled " : "Sold ";
                    notifications.raise(portfolio, all ? NotificationType.EXIT : NotificationType.PARTIAL_EXIT,
                            "fill:" + e.ref(), what + e.quantity() + " " + e.contract(),
                            all ? "Paper position closed." : "Paper partial exit; " + p.quantity + " still held.");
                    if (!p.recovered && p.cost.signum() > 0 && p.proceeds.compareTo(p.cost) >= 0 && !all) {
                        p.recovered = true;
                        notifications.raise(portfolio, NotificationType.CAPITAL_RECOVERED,
                                "recovered:" + e.contract() + ":" + p.opening, "Capital recovered on " + e.contract(),
                                "Sales have returned the " + plain(p.cost) + " this position cost, commissions included; the "
                                        + p.quantity + " still held are running on gains.");
                    }
                    if (all) {
                        positions.remove(e.contract());
                    }
                }
                default -> {
                }
            }
        }
    }

    /**
     * Raises an outage or risk notification for a tick that could not trade normally, once a day each. A
     * tick in which the risk check rejected an order raises a risk notification whatever its status.
     */
    public void fromTick(TickReport tick) {
        String day = tick.at().atZone(MarketTime.ZONE).toLocalDate().toString();
        String detail = tick.notes().isEmpty() ? "" : String.join(" ", tick.notes());
        switch (tick.status()) {
            case OUTAGE -> notifications.raise(tick.portfolio(), NotificationType.OUTAGE, "outage:" + day,
                    "Paper broker unreachable", "Nothing was sent while it was down. " + detail);
            case BLOCKED -> notifications.raise(tick.portfolio(), NotificationType.RISK_BREACH, "blocked:" + day,
                    "New paper positions paused", detail);
            case HALTED -> notifications.raise(tick.portfolio(), NotificationType.RISK_BREACH, "halted:" + day,
                    "Kill switch is on", "Only exits are being considered. " + detail);
            default -> {
            }
        }
        if (!tick.riskRejections().isEmpty()) {
            notifications.raise(tick.portfolio(), NotificationType.RISK_BREACH, "risk:" + day,
                    "Risk limits stopped a paper trade", String.join("; ", tick.riskRejections()));
        }
    }

    private static String plain(BigDecimal v) {
        return v == null ? "?" : v.setScale(2, RoundingMode.HALF_EVEN).toPlainString();
    }

    private static final class Position {
        long quantity;
        BigDecimal cost = BigDecimal.ZERO;
        BigDecimal proceeds = BigDecimal.ZERO;
        String opening;
        boolean recovered;
    }
}
