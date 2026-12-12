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
 *       {@link OptionsLevel#COVERED} and must be covered: a call by shares already held, a put by
 *       options buying power for the strike.</li>
 *   <li>Several legs need {@link OptionsLevel#SPREADS}, at most the broker's leg limit, one
 *       underlying, no contract twice, leg ratios with no common factor, and every short leg
 *       covered by a long leg of the same right in the same order (Alpaca refuses uncovered short
 *       legs in a multi-leg order).</li>
 *   <li>Closing a position needs a position on the right side with enough contracts.</li>
 *   <li>A debit must fit within options buying power.</li>
 *   <li>Market orders only while the market is open; no opening orders in a contract that has
 *       expired, or that expires today after 3:30 p.m. New York time.</li>
 * </ul>
 */
public final class OrderEligibility {

    /** Contracts per standard US equity option. Adjusted contracts are checked with their own multiplier. */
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

    public static Decision check(BrokerOrderRequest order, BrokerAccount account, List<BrokerPosition> positions,
            BrokerCapabilities capabilities, MarketClock clock, Instant now) {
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

        Map<String, Long> held = holdings(positions);
        if (order.isMultiLeg()) {
            checkMultiLeg(order, account, reasons);
        } else {
            checkSingleLeg(order, account, held, reasons);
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

    private static void checkSingleLeg(BrokerOrderRequest order, BrokerAccount account, Map<String, Long> held,
            List<String> reasons) {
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
                long shares = held.getOrDefault(contract.root(), 0L);
                long needed = contracts * STANDARD_MULTIPLIER;
                if (shares < needed) {
                    reasons.add("Selling " + contracts + " " + contract.compact() + " needs " + needed
                            + " shares of " + contract.root() + " to cover it; " + shares + " are held");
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
        Map<OptionRight, Integer> shortOpen = new HashMap<>();
        Map<OptionRight, Integer> longOpen = new HashMap<>();
        for (BrokerOrderRequest.Leg leg : order.legs()) {
            roots.add(underlyingOf(leg.contract().root()));
            if (!contracts.add(leg.contract().canonical())) {
                reasons.add(leg.contract().compact() + " appears in more than one leg");
            }
            gcd = gcd(gcd, leg.ratio());
            if (leg.opensShort()) {
                shortOpen.merge(leg.contract().right(), leg.ratio(), Integer::sum);
            } else if (leg.opensLong()) {
                longOpen.merge(leg.contract().right(), leg.ratio(), Integer::sum);
            }
        }
        if (roots.size() > 1) {
            reasons.add("All legs of a multi-leg order must be on one underlying");
        }
        if (gcd != 1) {
            reasons.add("Leg ratios must have no common factor; divide them by " + gcd);
        }
        for (Map.Entry<OptionRight, Integer> e : shortOpen.entrySet()) {
            int covering = longOpen.getOrDefault(e.getKey(), 0);
            if (covering < e.getValue()) {
                reasons.add("Every short " + e.getKey().name().toLowerCase()
                        + " leg must be covered by a long " + e.getKey().name().toLowerCase() + " leg in the same order");
            }
        }
    }

    private static void checkCloses(BrokerOrderRequest order, Map<String, Long> held, List<String> reasons) {
        for (BrokerOrderRequest.Leg leg : order.legs()) {
            if (leg.effect() != PositionEffect.CLOSE) {
                continue;
            }
            long position = held.getOrDefault(leg.contract().compact(), 0L);
            long closing = (long) order.quantity() * leg.ratio();
            // Selling to close needs a long position; buying to close needs a short one.
            long available = leg.side() == LegSide.SELL ? position : -position;
            if (available < closing) {
                reasons.add("Closing " + closing + " " + leg.contract().compact() + " needs a "
                        + (leg.side() == LegSide.SELL ? "long" : "short") + " position of at least " + closing
                        + "; the account holds " + position);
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

    /** Net signed holdings by broker symbol: tickers for shares, compact OCC symbols for options. */
    private static Map<String, Long> holdings(List<BrokerPosition> positions) {
        Map<String, Long> held = new HashMap<>();
        if (positions != null) {
            for (BrokerPosition p : positions) {
                String key = p.isOption() ? p.option().compact() : p.symbol();
                held.merge(key, p.quantity(), Long::sum);
            }
        }
        return held;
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
