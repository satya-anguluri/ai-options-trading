package com.aioptionstrading.paper;

import com.aioptionstrading.broker.BrokerFill;
import com.aioptionstrading.broker.OptionEvent;
import com.aioptionstrading.common.MarketTime;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * A paper portfolio's timestamped performance record: every fill, commission, settlement, operating
 * cost and equity reading, losses included. It is rebuilt from its {@link LedgerStore}, so it
 * survives restarts, and recording the same thing twice changes nothing.
 */
public class PerformanceLedger {

    private static final BigDecimal MULTIPLIER = BigDecimal.valueOf(100);

    private final String portfolio;
    private final BigDecimal startingCash;
    private final LedgerStore store;

    public PerformanceLedger(String portfolio, BigDecimal startingCash, LedgerStore store) {
        this.portfolio = Objects.requireNonNull(portfolio, "portfolio");
        this.startingCash = Objects.requireNonNull(startingCash, "startingCash");
        this.store = Objects.requireNonNull(store, "store");
    }

    public String portfolio() {
        return portfolio;
    }

    public BigDecimal startingCash() {
        return startingCash;
    }

    public List<LedgerEntry> entries() {
        return store.entries(portfolio);
    }

    /**
     * Every entry in the order things happened. Stores return entries in the order they were added,
     * which is not always execution order: fills are collected order by order. The sort is stable,
     * so entries at the same moment keep the order they were added in (a commission before its fill).
     */
    public List<LedgerEntry> chronological() {
        List<LedgerEntry> all = new ArrayList<>(entries());
        all.sort(Comparator.comparing(LedgerEntry::at));
        return all;
    }

    public void recordOrder(String clientOrderId, String contract, int quantity, Instant at, String note) {
        store.append(new LedgerEntry(portfolio, at, LedgerEntry.Kind.ORDER, clientOrderId, contract, quantity, null,
                BigDecimal.ZERO, note));
    }

    /**
     * Records a fill and its commission. Returns false when the fill was already recorded. The
     * commission goes in first so that it belongs to the trade the fill opens or closes.
     */
    public boolean recordFill(BrokerFill fill, BigDecimal commissionPerContract) {
        boolean buy = "buy".equalsIgnoreCase(fill.side());
        LedgerEntry.Kind kind = buy ? LedgerEntry.Kind.BUY : LedgerEntry.Kind.SELL;
        if (hasFill(fill.brokerFillId())) {
            return false;
        }
        BigDecimal gross = fill.price().multiply(BigDecimal.valueOf(fill.quantity())).multiply(MULTIPLIER);
        if (commissionPerContract.signum() > 0) {
            store.append(new LedgerEntry(portfolio, fill.executedAt(), LedgerEntry.Kind.COMMISSION, fill.brokerFillId(),
                    fill.symbol(), fill.quantity(), commissionPerContract,
                    commissionPerContract.multiply(BigDecimal.valueOf(fill.quantity())).negate(), null));
        }
        return store.append(new LedgerEntry(portfolio, fill.executedAt(), kind, fill.brokerFillId(), fill.symbol(),
                fill.quantity(), fill.price(), buy ? gross.negate() : gross, null));
    }

    /**
     * Records an expiration or exercise. Paper portfolios only hold long contracts, and a settlement
     * closes them, so the quantity is kept as the number of contracts closed whatever sign the broker
     * reports it with (Alpaca reports expirations of long contracts as negative).
     */
    public boolean recordSettlement(OptionEvent event, Instant at) {
        int quantity = event.quantity() == null ? 0 : event.quantity().abs().intValue();
        return store.append(new LedgerEntry(portfolio, at, LedgerEntry.Kind.SETTLEMENT, event.brokerEventId(),
                event.symbol(), quantity, event.price(), event.netAmount() == null ? BigDecimal.ZERO : event.netAmount(),
                event.description()));
    }

    public boolean recordAdoption(String contract, long quantity, BigDecimal costBasis, Instant at, String by) {
        return store.append(new LedgerEntry(portfolio, at, LedgerEntry.Kind.ADOPTED, contract + "@" + at, contract,
                (int) quantity, null, costBasis.negate(), "Adopted by " + by));
    }

    public boolean recordOperatingCost(LocalDate day, BigDecimal amount, Instant at) {
        return store.append(new LedgerEntry(portfolio, at, LedgerEntry.Kind.OPERATING_COST, day.toString(), null, 0,
                null, amount.negate(), "Daily share of the monthly operating cost"));
    }

    /** Records that a recorded order is known not to be at the broker, and why. */
    public boolean recordOrderResolved(String clientOrderId, Instant at, String why) {
        return store.append(new LedgerEntry(portfolio, at, LedgerEntry.Kind.ORDER_RESOLVED, clientOrderId, null, 0,
                null, BigDecimal.ZERO, why));
    }

    /** Client order ids recorded as known not to be at the broker. */
    public Set<String> resolvedOrderIds() {
        Set<String> ids = new HashSet<>();
        for (LedgerEntry e : entries()) {
            if (e.kind() == LedgerEntry.Kind.ORDER_RESOLVED) {
                ids.add(e.ref());
            }
        }
        return ids;
    }

    /** Records a contract's risk details as of {@code at}. */
    public boolean recordRiskInfo(String contract, RiskInfo info, Instant at) {
        return store.append(new LedgerEntry(portfolio, at, LedgerEntry.Kind.RISK_INFO, contract + "@" + at, contract,
                0, null, BigDecimal.ZERO, info.encode()));
    }

    /** The newest recorded risk details of each contract. */
    public Map<String, RiskInfo> riskInfo() {
        Map<String, RiskInfo> info = new HashMap<>();
        for (LedgerEntry e : chronological()) {
            if (e.kind() == LedgerEntry.Kind.RISK_INFO && e.note() != null) {
                info.put(e.contract(), RiskInfo.decode(e.note()));
            }
        }
        return info;
    }

    /** The highest equity recorded, and at least the starting cash. */
    public BigDecimal peakEquity() {
        BigDecimal peak = startingCash;
        for (LedgerEntry e : entries()) {
            if (e.kind() == LedgerEntry.Kind.EQUITY) {
                peak = peak.max(e.amount());
            }
        }
        return peak;
    }

    /** The first equity recorded on {@code day} in New York time, if any. */
    public Optional<BigDecimal> firstEquityOn(LocalDate day) {
        return chronological().stream()
                .filter(e -> e.kind() == LedgerEntry.Kind.EQUITY
                        && e.at().atZone(MarketTime.ZONE).toLocalDate().equals(day))
                .map(LedgerEntry::amount).findFirst();
    }

    /** When the first entry was recorded, if any. */
    public Optional<Instant> firstEntryAt() {
        return entries().stream().map(LedgerEntry::at).min(Comparator.naturalOrder());
    }

    public void recordEquity(Instant at, BigDecimal equity) {
        store.append(new LedgerEntry(portfolio, at, LedgerEntry.Kind.EQUITY, at.toString(), null, 0, null, equity,
                null));
    }

    /** The newest day whose operating cost is recorded, or null. */
    public LocalDate lastOperatingCostDay() {
        LocalDate last = null;
        for (LedgerEntry e : entries()) {
            if (e.kind() == LedgerEntry.Kind.OPERATING_COST) {
                LocalDate day = LocalDate.parse(e.ref());
                if (last == null || day.isAfter(last)) {
                    last = day;
                }
            }
        }
        return last;
    }

    /** Client order ids the engine sent, so their fills can be collected after a restart. */
    public List<String> orderIds() {
        return entries().stream().filter(e -> e.kind() == LedgerEntry.Kind.ORDER).map(LedgerEntry::ref).toList();
    }

    public boolean hasFill(String brokerFillId) {
        return entries().stream().anyMatch(e -> (e.kind() == LedgerEntry.Kind.BUY || e.kind() == LedgerEntry.Kind.SELL)
                && e.ref().equals(brokerFillId));
    }

    /** Contracts that have been partly or fully sold since they were bought. */
    public Set<String> soldContracts() {
        Set<String> sold = new HashSet<>();
        for (LedgerEntry e : entries()) {
            if (e.kind() == LedgerEntry.Kind.SELL || e.kind() == LedgerEntry.Kind.SETTLEMENT) {
                sold.add(e.contract());
            }
        }
        return sold;
    }

    /** Net contracts held according to the record, by compact OCC symbol. */
    public Map<String, Long> openQuantities() {
        Map<String, Long> open = new HashMap<>();
        for (LedgerEntry e : entries()) {
            switch (e.kind()) {
                case BUY, ADOPTED -> open.merge(e.contract(), (long) e.quantity(), Long::sum);
                case SELL, SETTLEMENT -> open.merge(e.contract(), (long) -e.quantity(), Long::sum);
                default -> {
                }
            }
        }
        open.values().removeIf(q -> q == 0);
        return open;
    }

    /** The summary, counting Monday to Friday as trading days; see {@link #summary(Predicate)}. */
    public Summary summary() {
        return summary(day -> day.getDayOfWeek().getValue() <= 5);
    }

    /**
     * Replays the record in the order things happened.
     *
     * @param tradingDay which dates the exchange was open; equity readings on other days still count
     *                   toward performance but not toward the number of trading days
     */
    public Summary summary(Predicate<LocalDate> tradingDay) {
        List<LedgerEntry> all = chronological();
        BigDecimal commissions = BigDecimal.ZERO;
        BigDecimal operating = BigDecimal.ZERO;
        BigDecimal equity = startingCash;
        BigDecimal peak = startingCash;
        BigDecimal maxDrawdown = BigDecimal.ZERO;
        Instant first = null;
        Instant last = null;
        Set<LocalDate> days = new HashSet<>();
        Map<String, RoundTrip> open = new HashMap<>();
        List<ClosedTrade> closed = new ArrayList<>();
        for (LedgerEntry e : all) {
            first = first == null || e.at().isBefore(first) ? e.at() : first;
            last = last == null || e.at().isAfter(last) ? e.at() : last;
            switch (e.kind()) {
                case COMMISSION -> {
                    commissions = commissions.add(e.amount().negate());
                    open.computeIfAbsent(e.contract(), RoundTrip::new).add(e.amount(), 0, e.at());
                }
                case OPERATING_COST -> operating = operating.add(e.amount().negate());
                case EQUITY -> {
                    equity = e.amount();
                    LocalDate day = e.at().atZone(MarketTime.ZONE).toLocalDate();
                    if (tradingDay.test(day)) {
                        days.add(day);
                    }
                    // Operating costs never reduce the broker's equity, so drawdown is measured on
                    // equity less the costs charged so far, as the net result is.
                    BigDecimal net = equity.subtract(operating);
                    peak = peak.max(net);
                    if (peak.signum() > 0) {
                        maxDrawdown = maxDrawdown.max(peak.subtract(net).divide(peak, 6, RoundingMode.HALF_EVEN));
                    }
                }
                case BUY, ADOPTED -> open.computeIfAbsent(e.contract(), RoundTrip::new).add(e.amount(), e.quantity(),
                        e.at());
                case SELL, SETTLEMENT -> {
                    RoundTrip trip = open.computeIfAbsent(e.contract(), RoundTrip::new);
                    trip.add(e.amount(), -e.quantity(), e.at());
                    if (trip.quantity <= 0) {
                        closed.add(new ClosedTrade(trip.contract, trip.opened, e.at(), trip.cash));
                        open.remove(e.contract());
                    }
                }
                default -> {
                }
            }
        }
        BigDecimal net = equity.subtract(startingCash).subtract(operating);
        return new Summary(portfolio, startingCash, equity, peak, maxDrawdown, commissions, operating, net,
                List.copyOf(closed), days.size(), first, last);
    }

    /** A position from first purchase to the sale or settlement that emptied it, commissions included. */
    public record ClosedTrade(String contract, Instant opened, Instant closed, BigDecimal pnl) {
        public boolean win() {
            return pnl.signum() > 0;
        }
    }

    /**
     * @param peakEquity    the highest equity less the operating costs charged by then
     * @param maxDrawdown   the largest fall from that peak, measured the same way
     * @param netAfterCosts equity change less operating costs; commissions are already in equity
     * @param tradingDays   distinct exchange sessions with an equity reading
     */
    public record Summary(String portfolio, BigDecimal startingCash, BigDecimal equity, BigDecimal peakEquity,
            BigDecimal maxDrawdown, BigDecimal commissions, BigDecimal operatingCosts, BigDecimal netAfterCosts,
            List<ClosedTrade> closedTrades, int tradingDays, Instant from, Instant to) {

        public long wins() {
            return closedTrades.stream().filter(ClosedTrade::win).count();
        }

        public long losses() {
            return closedTrades.size() - wins();
        }
    }

    private static final class RoundTrip {
        final String contract;
        long quantity;
        BigDecimal cash = BigDecimal.ZERO;
        Instant opened;

        RoundTrip(String contract) {
            this.contract = contract;
        }

        void add(BigDecimal amount, long qty, Instant at) {
            cash = cash.add(amount);
            quantity += qty;
            if (opened == null) {
                opened = at;
            }
        }
    }
}
