package com.aioptionstrading.paper;

import com.aioptionstrading.broker.BrokerFill;
import com.aioptionstrading.broker.OptionEvent;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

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

    public boolean recordSettlement(OptionEvent event, Instant at) {
        int quantity = event.quantity() == null ? 0 : event.quantity().intValue();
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

    public Summary summary() {
        List<LedgerEntry> all = entries();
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
                    days.add(e.at().atZone(com.aioptionstrading.common.MarketTime.ZONE).toLocalDate());
                    peak = peak.max(equity);
                    if (peak.signum() > 0) {
                        maxDrawdown = maxDrawdown.max(peak.subtract(equity).divide(peak, 6, RoundingMode.HALF_EVEN));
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
     * @param netAfterCosts equity change less operating costs; commissions are already in equity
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
