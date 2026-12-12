package com.aioptionstrading.arena;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Replays a strategy day by day. Decisions are made after a day's close from the point-in-time view
 * and filled at the next day's quotes: buys at the ask and sells at the bid, each worsened by the
 * slippage, plus fees. So no decision is ever filled at a price it already saw. An order with no
 * quote the next day is dropped and counted. Contracts still open on their expiry date settle at
 * intrinsic value from the underlying's close on that date, after that day's fills, without fees. A
 * position with no quote at the end of the data is written off at zero, never sold at a stale mark,
 * and counted. Operating costs are charged every calendar day once the account is funded.
 * Deterministic: the same dataset, strategy and settings always give the same result.
 */
public final class Simulator {

    public record Scenario(double capital, CapitalMode mode) {
        public Scenario {
            if (!(capital > 0)) {
                throw new IllegalArgumentException("capital must be positive");
            }
        }
    }

    public record Combo(EntryStyle entry, ExitStyle exit) {
    }

    /**
     * @param dates the day of each equity value
     * @param tradedPremium premium bought and sold, for turnover
     * @param unfilled orders dropped because the next day had no quote
     * @param writtenOff positions with no quote at the end of the data, written off at zero
     */
    public record Result(List<Trade> trades, List<LocalDate> dates, List<Double> equity, double operatingCosts,
            double fees, double tradedPremium, int unfilled, int writtenOff) {
        public Result {
            trades = List.copyOf(trades);
            dates = List.copyOf(dates);
            equity = List.copyOf(equity);
        }

        public Result(List<Trade> trades, List<LocalDate> dates, List<Double> equity, double operatingCosts,
                double fees, double tradedPremium, int unfilled) {
            this(trades, dates, equity, operatingCosts, fees, tradedPremium, unfilled, 0);
        }
    }

    private static final class Position {
        final Instrument instrument;
        int contracts;
        double averageCost;
        /** The first fill's date; a staging plan registered before any fill takes it from that fill. */
        LocalDate opened;
        final String entryReason;
        double peak;
        double lastMark;
        int tranchesLeft;
        int trancheSize;
        boolean addPending;
        int addSize;
        boolean partialTaken;

        Position(Instrument instrument, LocalDate opened, String entryReason) {
            this.instrument = instrument;
            this.opened = opened;
            this.entryReason = entryReason;
        }
    }

    private record Order(Instrument instrument, boolean buy, int contracts, String reason) {
    }

    private static final String PARTIAL = "partial";
    private static final String EXPIRY_EXIT = "expiry exit";
    private static final String SETTLED = "expiry";
    private static final String WRITTEN_OFF = "written off: no quote at end of data";

    private final Assumptions a;

    public Simulator(Assumptions assumptions) {
        this.a = assumptions;
    }

    /**
     * @param comboFor the entry and exit styles for new entries on a day, or {@code null} for no new
     *     entries that day (exits still run). Lets walk-forward switch styles between test windows.
     */
    public Result run(List<MarketDay> days, ArenaStrategy strategy, Scenario scenario,
            Function<LocalDate, Combo> comboFor) {
        return run(days, strategy, scenario, comboFor, null);
    }

    /**
     * @param fundedFrom the first day the account holds the scenario's capital and pays operating
     *     costs, or {@code null} for the first day. Earlier days only warm up the strategy's view, so
     *     a walk-forward test starts with the full capital however much training history precedes it.
     */
    public Result run(List<MarketDay> days, ArenaStrategy strategy, Scenario scenario,
            Function<LocalDate, Combo> comboFor, LocalDate fundedFrom) {
        double cash = scenario.capital();
        Map<String, Position> open = new LinkedHashMap<>();
        Map<String, Instrument> known = new LinkedHashMap<>();
        List<Order> pending = new ArrayList<>();
        List<Trade> trades = new ArrayList<>();
        List<LocalDate> dates = new ArrayList<>();
        List<Double> equity = new ArrayList<>();
        double opCost = 0;
        double fees = 0;
        double premium = 0;
        int unfilled = 0;
        int writtenOff = 0;
        Map<String, Combo> comboOf = new LinkedHashMap<>();

        for (int d = 0; d < days.size(); d++) {
            MarketDay day = days.get(d);
            PointInTimeView view = new PointInTimeView(days, d);
            day.instruments().forEach(i -> known.putIfAbsent(i.key(), i));

            // 1. Fill yesterday's orders at today's quotes.
            for (Order o : pending) {
                Quote q = day.quotes().get(o.instrument().key());
                if (q == null || (o.buy() && q.ask() <= 0)) {
                    unfilled++;
                    if (o.buy()) {
                        open.computeIfPresent(o.instrument().key(), (k, p) -> p.contracts == 0 ? null : p);
                    }
                    continue;
                }
                int mult = o.instrument().multiplier();
                if (o.buy()) {
                    double price = q.ask() * (1 + a.slippage());
                    double perContract = price * mult + a.feePerContract();
                    int n = Math.min(o.contracts(), (int) Math.floor(cash / perContract));
                    if (n < 1) {
                        unfilled++;
                        open.computeIfPresent(o.instrument().key(), (k, p) -> p.contracts == 0 ? null : p);
                        continue;
                    }
                    cash -= perContract * n;
                    fees += a.feePerContract() * n;
                    premium += price * mult * n;
                    Position p = open.computeIfAbsent(o.instrument().key(),
                            k -> new Position(o.instrument(), day.date(), o.reason()));
                    if (p.contracts == 0) {
                        p.opened = day.date();
                    }
                    double costPerShare = price + a.feePerContract() / mult;
                    p.averageCost = (p.averageCost * p.contracts + costPerShare * n) / (p.contracts + n);
                    p.contracts += n;
                    p.peak = Math.max(p.peak, q.mid());
                    p.lastMark = q.mid();
                } else {
                    Position p = open.get(o.instrument().key());
                    if (p == null) {
                        continue;
                    }
                    double price = q.bid() * (1 - a.slippage());
                    int n = Math.min(o.contracts(), p.contracts);
                    if (o.reason().equals(PARTIAL)) {
                        p.partialTaken = true;
                    }
                    double[] r = close(p, n, price, day.date(), o.reason(), false, trades);
                    cash += r[0];
                    fees += r[1];
                    premium += price * mult * n;
                    if (p.contracts == 0) {
                        open.remove(p.instrument.key());
                    }
                }
            }
            pending.clear();

            // 2. Settle what is left of options on or past their expiry, after the day's fills, at
            // intrinsic value from the underlying's close on the expiry date itself.
            for (Position p : List.copyOf(open.values())) {
                if (p.contracts == 0 || p.instrument.expiry().isAfter(day.date())) {
                    continue;
                }
                Bar bar = closeOnOrBefore(days, d, p.instrument.underlying(), p.instrument.expiry());
                if (bar != null) {
                    double value = p.instrument.intrinsic(bar.close());
                    cash += close(p, p.contracts, value, day.date(), SETTLED, true, trades)[0];
                    open.remove(p.instrument.key());
                }
            }

            // 3. Operating costs for the calendar days since the last trading day, once funded.
            if (fundedFrom == null || !day.date().isBefore(fundedFrom)) {
                long calendarDays = d == 0 ? 1 : ChronoUnit.DAYS.between(days.get(d - 1).date(), day.date());
                double cost = a.monthlyOperatingCost() * 12 / 365.0 * calendarDays;
                cash -= cost;
                opCost += cost;
            }

            // 4. Mark to market.
            double marked = cash;
            for (Position p : open.values()) {
                Quote q = day.quotes().get(p.instrument.key());
                if (q != null) {
                    p.lastMark = q.mid();
                    p.peak = Math.max(p.peak, q.mid());
                }
                marked += p.lastMark * p.instrument.multiplier() * p.contracts;
            }
            dates.add(day.date());
            equity.add(marked);

            boolean last = d == days.size() - 1;
            if (last) {
                for (Position p : List.copyOf(open.values())) {
                    if (p.contracts == 0) {
                        continue;
                    }
                    Quote q = day.quotes().get(p.instrument.key());
                    if (q == null) {
                        // Nothing to sell into: no proceeds are invented from a stale mark.
                        close(p, p.contracts, 0, day.date(), WRITTEN_OFF, true, trades);
                        writtenOff++;
                        open.remove(p.instrument.key());
                        continue;
                    }
                    double price = q.bid() * (1 - a.slippage());
                    int n = p.contracts;
                    double[] r = close(p, n, price, day.date(), "end of data", false, trades);
                    cash += r[0];
                    fees += r[1];
                    premium += price * p.instrument.multiplier() * n;
                    open.remove(p.instrument.key());
                }
                equity.set(equity.size() - 1, cash);
                break;
            }

            // 5. Exits, to fill tomorrow.
            Set<String> selling = new HashSet<>();
            for (Position p : open.values()) {
                String reason = exitReason(p, comboOf.get(p.instrument.key()), strategy, view);
                if (reason != null) {
                    int n = reason.equals(PARTIAL) ? Math.max(1, p.contracts / 2) : p.contracts;
                    pending.add(new Order(p.instrument, false, n, reason));
                    selling.add(p.instrument.key());
                }
            }

            // 6. Entries and adds, to fill tomorrow.
            Combo combo = comboFor.apply(day.date());
            if (combo == null) {
                continue;
            }
            List<Proposal> proposals = strategy.propose(view);
            Set<String> wanted = new HashSet<>();
            proposals.forEach(pr -> wanted.add(pr.instrumentKey()));
            for (Position p : open.values()) {
                if (selling.contains(p.instrument.key())) {
                    continue;
                }
                if (p.tranchesLeft > 0) {
                    if (wanted.contains(p.instrument.key())) {
                        pending.add(new Order(p.instrument, true, p.trancheSize, p.entryReason));
                        p.tranchesLeft--;
                    } else {
                        p.tranchesLeft = 0;
                    }
                }
                if (p.addPending && p.lastMark > 0) {
                    double move = p.lastMark / p.averageCost - 1;
                    Combo c = comboOf.get(p.instrument.key());
                    boolean add = c != null && (c.entry() == EntryStyle.AVERAGE_DOWN ? move <= -a.addTrigger()
                            : move >= a.addTrigger());
                    if (add) {
                        pending.add(new Order(p.instrument, true, p.addSize, p.entryReason));
                        p.addPending = false;
                    }
                }
            }
            double sizing = scenario.mode() == CapitalMode.FIXED ? Math.min(scenario.capital(), marked) : marked;
            int slots = a.maxPositions() - open.size();
            for (Proposal pr : proposals) {
                if (slots <= 0) {
                    break;
                }
                if (open.containsKey(pr.instrumentKey())) {
                    continue;
                }
                Instrument inst = known.get(pr.instrumentKey());
                Quote q = day.quotes().get(pr.instrumentKey());
                if (inst == null || q == null || q.ask() <= 0) {
                    continue;
                }
                int full = (int) Math.floor(sizing * a.riskPerTrade() / (q.ask() * inst.multiplier()));
                int first;
                Position p = new Position(inst, day.date(), pr.reason());
                switch (combo.entry()) {
                    case SINGLE -> first = full;
                    case STAGED -> {
                        p.trancheSize = Math.max(1, full / 3);
                        p.tranchesLeft = full >= 3 ? 2 : 0;
                        first = full >= 3 ? p.trancheSize : full;
                    }
                    case AVERAGE_DOWN, AVERAGE_UP -> {
                        first = Math.max(1, full / 2);
                        p.addSize = full - first;
                        p.addPending = p.addSize > 0;
                    }
                    case ADAPTIVE -> first = (int) Math.floor(full * pr.confidence());
                    default -> throw new IllegalStateException();
                }
                if (first < 1 || full < 1) {
                    continue;
                }
                pending.add(new Order(inst, true, first, pr.reason()));
                comboOf.put(inst.key(), combo);
                if (p.tranchesLeft > 0 || p.addPending) {
                    open.put(inst.key(), p);
                }
                slots--;
            }
            // Positions registered only to remember staging plans have no contracts until filled.
            open.values().removeIf(p -> p.contracts == 0 && pending.stream()
                    .noneMatch(o -> o.buy() && o.instrument().key().equals(p.instrument.key())));
        }
        return new Result(trades, dates, equity, opCost, fees, premium, unfilled, writtenOff);
    }

    /** The underlying's bar on the expiry date, or the last one before it when that day has none. */
    private static Bar closeOnOrBefore(List<MarketDay> days, int today, String underlying, LocalDate expiry) {
        for (int i = today; i >= 0; i--) {
            MarketDay day = days.get(i);
            if (day.date().isAfter(expiry)) {
                continue;
            }
            Bar bar = day.bars().get(underlying);
            if (bar != null) {
                return bar;
            }
        }
        return null;
    }

    private String exitReason(Position p, Combo combo, ArenaStrategy strategy, PointInTimeView view) {
        if (p.contracts == 0 || p.averageCost <= 0) {
            return null;
        }
        double ret = p.lastMark / p.averageCost - 1;
        if (ChronoUnit.DAYS.between(view.date(), p.instrument.expiry()) <= a.exitDaysBeforeExpiry()) {
            return EXPIRY_EXIT;
        }
        if (ret <= -a.stopLoss()) {
            return "stop";
        }
        if (ChronoUnit.DAYS.between(p.opened, view.date()) >= a.maxHoldDays()) {
            return "max hold";
        }
        ExitStyle style = combo == null ? ExitStyle.FIXED : combo.exit();
        return switch (style) {
            case FIXED -> ret >= a.profitTarget() ? "target" : null;
            case TRAILING -> p.peak / p.averageCost - 1 >= a.profitTarget() && p.lastMark <= p.peak * (1 - a.trail())
                    ? "trail" : null;
            case PARTIAL -> ret >= 2 * a.profitTarget() ? "target"
                    : !p.partialTaken && ret >= a.profitTarget() && p.contracts > 1 ? PARTIAL : null;
            case ADAPTIVE -> strategy.thesisInvalid(view, p.instrument.key()) ? "invalidated" : null;
        };
    }

    /**
     * Closes {@code n} contracts at {@code price} per share; returns cash received and fees paid.
     *
     * @param noSale true for an expiry settlement or a write-off, which pay no commission; every sale
     *     in the market pays it, including one placed early because expiry was near
     */
    private double[] close(Position p, int n, double price, LocalDate date, String reason, boolean noSale,
            List<Trade> trades) {
        int mult = p.instrument.multiplier();
        double fee = noSale ? 0 : a.feePerContract() * n;
        double cash = price * mult * n - fee;
        double pnl = cash - p.averageCost * mult * n;
        trades.add(new Trade(p.instrument.key(), p.opened, date, n, round(p.averageCost), round(price),
                round(fee + a.feePerContract() * n), round(pnl), p.entryReason, reason));
        p.contracts -= n;
        return new double[] {cash, fee};
    }

    static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
