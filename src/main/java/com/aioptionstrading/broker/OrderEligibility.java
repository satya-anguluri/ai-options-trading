package com.aioptionstrading.broker;

import com.aioptionstrading.common.MarketTime;
import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.order.OrderType;
import com.aioptionstrading.order.PositionEffect;
import com.aioptionstrading.strategy.LegSide;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Checks an order against the account's permissions, the broker's capabilities and the market
 * calendar before it is sent, so an order the platform must not place never reaches the broker.
 * The broker still runs its own checks; these are a stricter first gate, not a replacement.
 *
 * <ul>
 *   <li>The account must be able to trade and have options enabled.</li>
 *   <li>Buying to open one leg needs level {@link OptionsLevel#LONG}; selling to open one leg needs
 *       {@link OptionsLevel#COVERED} and must be covered: a call by shares already held that are
 *       not already covering a held short call or a working sell-to-open call order, a put by
 *       options buying power for the strike.</li>
 *   <li>Several legs need {@link OptionsLevel#SPREADS}, at most the broker's leg limit, one
 *       underlying, no contract twice, leg ratios with no common factor, and every short leg
 *       covered by a long leg of the same right in the same order (Alpaca refuses uncovered short
 *       legs in a multi-leg order). A long leg covers a short leg only if it expires no earlier.</li>
 *   <li>Closing a position needs a position on the right side with enough contracts that are not
 *       already reserved by working closing orders.</li>
 *   <li>Only standard contracts of {@value #STANDARD_MULTIPLIER} shares: adjusted contracts (a root
 *       ending in a digit, or a held position whose multiplier is not standard) are refused,
 *       because their deliverable is not known here.</li>
 *   <li>A debit must fit within options buying power.</li>
 *   <li>Market orders only while the market is open; no opening orders in a contract that has
 *       expired, or that expires today after 3:30 p.m. New York time.</li>
 * </ul>
 */
public final class OrderEligibility {

    /**
     * Shares per standard US equity option. The checks assume it for every contract, so adjusted
     * contracts, whose deliverable differs, are refused rather than checked with a wrong number.
     */
    public static final int STANDARD_MULTIPLIER = 100;

    /** After this time on expiration day, Alpaca stops accepting orders that open positions in that day's contracts. */
    public static final LocalTime SAME_DAY_EXPIRY_CUTOFF = LocalTime.of(15, 30);

    private OrderEligibility() {
    }

    /** The result of a check: empty {@code reasons} means the order may be sent. */
    public record Decision(List<String> reasons) {

        public Decision {
            reasons = List.copyOf(reasons);
        }

        public boolean eligible() {
            return reasons.isEmpty();
        }

        /** Throws {@link OrderNotEligibleException} naming every reason, unless eligible. */
        public void requireEligible() {
            if (!eligible()) {
                throw new OrderNotEligibleException(reasons);
            }
        }
    }

    /** Checks with no working orders known; see the overload that takes them. */
    public static Decision check(BrokerOrderRequest order, BrokerAccount account, List<BrokerPosition> positions,
            BrokerCapabilities capabilities, MarketClock clock, Instant now) {
        return check(order, account, positions, List.of(), capabilities, clock, now);
    }

    /**
     * @param openOrders the account's working orders, so shares already promised to a working
     *                   sell-to-open call order are not counted as cover twice
     */
    public static Decision check(BrokerOrderRequest order, BrokerAccount account, List<BrokerPosition> positions,
            List<BrokerOrder> openOrders, BrokerCapabilities capabilities, MarketClock clock, Instant now) {
        Objects.requireNonNull(order, "order");
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(capabilities, "capabilities");
        Objects.requireNonNull(now, "now");
        List<String> reasons = new ArrayList<>();

        if (!account.canTrade()) {
            reasons.add("The broker account cannot place orders right now (status " + account.status() + ")");
        }
        if (account.optionsLevel() == OptionsLevel.NONE) {
            reasons.add("Options trading is not enabled on the broker account");
        }
        if (order.legs().size() > capabilities.maxLegs()) {
            reasons.add("The broker accepts at most " + capabilities.maxLegs() + " legs per order");
        }
        if (order.type() == OrderType.MARKET && (clock == null || !clock.open())) {
            reasons.add("Market orders for options are only accepted while the market is open");
        }
        checkExpiries(order, now, reasons);
        List<BrokerPosition> held = positions == null ? List.of() : positions;
        checkStandard(order, held, reasons);

        if (order.isMultiLeg()) {
            checkMultiLeg(order, account, reasons);
        } else {
            checkSingleLeg(order, account, held, openOrders == null ? List.of() : openOrders, reasons);
        }
        checkCloses(order, held, reasons);
        checkDebit(order, account, reasons);
        return new Decision(reasons);
    }

    private static void checkExpiries(BrokerOrderRequest order, Instant now, List<String> reasons) {
        ZonedDateTime local = now.atZone(MarketTime.ZONE);
        LocalDate today = local.toLocalDate();
        for (BrokerOrderRequest.Leg leg : order.legs()) {
            LocalDate expiry = leg.contract().expiration();
            if (expiry.isBefore(today)) {
                reasons.add(leg.contract().compact() + " has expired");
            } else if (leg.effect() == PositionEffect.OPEN && expiry.equals(today)
                    && !local.toLocalTime().isBefore(SAME_DAY_EXPIRY_CUTOFF)) {
                reasons.add("New positions in " + leg.contract().compact()
                        + " cannot be opened after 3:30 p.m. New York time on its expiration day");
            }
        }
    }

    private static void checkStandard(BrokerOrderRequest order, List<BrokerPosition> held, List<String> reasons) {
        for (BrokerOrderRequest.Leg leg : order.legs()) {
            String root = leg.contract().root();
            boolean adjustedRoot = !root.isEmpty() && Character.isDigit(root.charAt(root.length() - 1));
            boolean adjustedPosition = held.stream().anyMatch(p -> p.isOption()
                    && p.option().compact().equals(leg.contract().compact())
                    && p.multiplier() != STANDARD_MULTIPLIER);
            if (adjustedRoot || adjustedPosition) {
                reasons.add(leg.contract().compact() + " looks like an adjusted contract; only standard "
                        + STANDARD_MULTIPLIER + "-share contracts are supported");
            }
        }
    }

    private static void checkSingleLeg(BrokerOrderRequest order, BrokerAccount account, List<BrokerPosition> held,
            List<BrokerOrder> openOrders, List<String> reasons) {
        BrokerOrderRequest.Leg leg = order.legs().get(0);
        if (leg.ratio() != 1) {
            reasons.add("A single-leg order must have a ratio of 1");
        }
        if (leg.opensLong() && !account.optionsLevel().allows(OptionsLevel.LONG)) {
            reasons.add("Buying options to open needs options level 2; the account is at "
                    + level(account.optionsLevel()));
        }
        if (leg.opensShort()) {
            if (!account.optionsLevel().allows(OptionsLevel.COVERED)) {
                reasons.add("Selling options to open needs options level 1");
            }
            OccSymbol contract = leg.contract();
            long contracts = (long) order.quantity();
            if (contract.right() == OptionRight.CALL) {
                long shares = held.stream().filter(p -> !p.isOption() && p.symbol().equals(contract.root()))
                        .mapToLong(BrokerPosition::quantity).sum();
                long committed = (uncoveredShortCalls(contract.root(), held)
                        + workingCallSales(contract.root(), openOrders)) * STANDARD_MULTIPLIER;
                long free = Math.max(0, shares - committed);
                long needed = contracts * STANDARD_MULTIPLIER;
                if (free < needed) {
                    reasons.add("Selling " + contracts + " " + contract.compact() + " needs " + needed
                            + " shares of " + contract.root() + " to cover it; " + shares + " are held and "
                            + Math.min(shares, committed) + " of them already cover other calls");
                }
            } else {
                BigDecimal needed = contract.strike().multiply(BigDecimal.valueOf(contracts * STANDARD_MULTIPLIER));
                if (account.optionsBuyingPower() == null || account.optionsBuyingPower().compareTo(needed) < 0) {
                    reasons.add("Selling " + contracts + " " + contract.compact() + " needs " + needed.toPlainString()
                            + " of options buying power to secure it");
                }
            }
        }
    }

    private static void checkMultiLeg(BrokerOrderRequest order, BrokerAccount account, List<String> reasons) {
        boolean opens = order.legs().stream().anyMatch(l -> l.effect() == PositionEffect.OPEN);
        if (opens && !account.optionsLevel().allows(OptionsLevel.SPREADS)) {
            reasons.add("Multi-leg orders that open positions need options level 3; the account is at "
                    + level(account.optionsLevel()));
        }
        Set<String> roots = new HashSet<>();
        Set<String> contracts = new HashSet<>();
        int gcd = 0;
        Map<OptionRight, List<Lot>> shortOpen = new HashMap<>();
        Map<OptionRight, List<Lot>> longOpen = new HashMap<>();
        for (BrokerOrderRequest.Leg leg : order.legs()) {
            roots.add(underlyingOf(leg.contract().root()));
            if (!contracts.add(leg.contract().canonical())) {
                reasons.add(leg.contract().compact() + " appears in more than one leg");
            }
            gcd = gcd(gcd, leg.ratio());
            Lot lot = new Lot(leg.contract().expiration(), leg.ratio());
            if (leg.opensShort()) {
                shortOpen.computeIfAbsent(leg.contract().right(), r -> new ArrayList<>()).add(lot);
            } else if (leg.opensLong()) {
                longOpen.computeIfAbsent(leg.contract().right(), r -> new ArrayList<>()).add(lot);
            }
        }
        if (roots.size() > 1) {
            reasons.add("All legs of a multi-leg order must be on one underlying");
        }
        if (gcd != 1) {
            reasons.add("Leg ratios must have no common factor; divide them by " + gcd);
        }
        for (Map.Entry<OptionRight, List<Lot>> e : shortOpen.entrySet()) {
            if (uncovered(e.getValue(), longOpen.getOrDefault(e.getKey(), List.of())) > 0) {
                String right = e.getKey().name().toLowerCase();
                reasons.add("Every short " + right + " leg must be covered by a long " + right
                        + " leg in the same order that expires no earlier");
            }
        }
    }

    private static void checkCloses(BrokerOrderRequest order, List<BrokerPosition> held, List<String> reasons) {
        for (BrokerOrderRequest.Leg leg : order.legs()) {
            if (leg.effect() != PositionEffect.CLOSE) {
                continue;
            }
            String symbol = leg.contract().compact();
            long position = 0;
            long free = 0;
            for (BrokerPosition p : held) {
                if (p.isOption() && p.option().compact().equals(symbol)) {
                    position += p.quantity();
                    free += p.availableQuantity();
                }
            }
            long closing = (long) order.quantity() * leg.ratio();
            // Selling to close needs a long position; buying to close needs a short one.
            long available = leg.side() == LegSide.SELL ? free : -free;
            if (available < closing) {
                reasons.add("Closing " + closing + " " + symbol + " needs a "
                        + (leg.side() == LegSide.SELL ? "long" : "short") + " position of at least " + closing
                        + " not already reserved by working orders; the account holds " + position + ", of which "
                        + free + " are free");
            }
        }
    }

    private static void checkDebit(BrokerOrderRequest order, BrokerAccount account, List<String> reasons) {
        if (order.limitPrice() == null) {
            return; // market orders: the broker checks buying power at the price it fills
        }
        boolean debit = order.isMultiLeg()
                ? order.limitPrice().signum() > 0
                : order.legs().get(0).side() == LegSide.BUY;
        boolean opens = order.legs().stream().anyMatch(l -> l.effect() == PositionEffect.OPEN);
        if (!debit || !opens) {
            return;
        }
        BigDecimal cost = order.limitPrice().abs()
                .multiply(BigDecimal.valueOf((long) order.quantity() * STANDARD_MULTIPLIER));
        if (account.optionsBuyingPower() == null || account.optionsBuyingPower().compareTo(cost) < 0) {
            reasons.add("The order could cost " + cost.toPlainString() + ", more than the options buying power of "
                    + (account.optionsBuyingPower() == null ? "0" : account.optionsBuyingPower().toPlainString()));
        }
    }

    /** Some contracts of one expiry, for matching short legs against long ones. */
    record Lot(LocalDate expiry, long quantity) {
    }

    /**
     * How many short contracts no long contract can cover, where a long covers a short only if it
     * expires on the same day or later. Shorts are matched latest expiry first; every long that
     * can cover a later short can also cover any earlier one, so the order of longs does not matter.
     */
    static long uncovered(List<Lot> shorts, List<Lot> longs) {
        List<Lot> sortedShorts = new ArrayList<>(shorts);
        sortedShorts.sort(Comparator.comparing(Lot::expiry).reversed());
        List<long[]> remaining = new ArrayList<>();
        List<LocalDate> expiries = new ArrayList<>();
        for (Lot l : longs) {
            remaining.add(new long[] {l.quantity()});
            expiries.add(l.expiry());
        }
        long left = 0;
        for (Lot s : sortedShorts) {
            long need = s.quantity();
            for (int i = 0; i < remaining.size() && need > 0; i++) {
                if (!expiries.get(i).isBefore(s.expiry())) {
                    long take = Math.min(need, remaining.get(i)[0]);
                    remaining.get(i)[0] -= take;
                    need -= take;
                }
            }
            left += need;
        }
        return left;
    }

    /** Held short calls on {@code root} that held long calls on it do not cover, so shares must. */
    private static long uncoveredShortCalls(String root, List<BrokerPosition> held) {
        List<Lot> shorts = new ArrayList<>();
        List<Lot> longs = new ArrayList<>();
        for (BrokerPosition p : held) {
            if (!p.isOption() || p.option().right() != OptionRight.CALL || !p.option().root().equals(root)) {
                continue;
            }
            Lot lot = new Lot(p.option().expiration(), Math.abs(p.quantity()));
            (p.quantity() < 0 ? shorts : longs).add(lot);
        }
        return uncovered(shorts, longs);
    }

    /** Contracts still to fill on working single-leg sell-to-open call orders on {@code root}. */
    private static long workingCallSales(String root, List<BrokerOrder> openOrders) {
        long contracts = 0;
        for (BrokerOrder o : openOrders) {
            if (!o.legs().isEmpty() || !"sell".equalsIgnoreCase(o.side()) || o.status().isTerminal()) {
                continue;
            }
            // An unknown intent is counted: assuming the shares are promised is the safe side.
            if (o.positionIntent() != null && !"sell_to_open".equalsIgnoreCase(o.positionIntent())) {
                continue;
            }
            OccSymbol contract;
            try {
                contract = OccSymbol.parse(o.symbol());
            } catch (RuntimeException e) {
                continue; // not an option order
            }
            if (contract.right() == OptionRight.CALL && contract.root().equals(root)) {
                contracts += Math.max(0, o.quantity() - o.filledQuantity());
            }
        }
        return contracts;
    }

    /** Weekly and other roots that share an underlying, such as SPXW for SPX. */
    static String underlyingOf(String root) {
        return switch (root) {
            case "SPXW" -> "SPX";
            case "NDXP" -> "NDX";
            case "RUTW" -> "RUT";
            case "VIXW" -> "VIX";
            default -> root;
        };
    }

    private static String level(OptionsLevel level) {
        return "level " + level.ordinal();
    }

    private static int gcd(int a, int b) {
        return b == 0 ? a : gcd(b, a % b);
    }
}
