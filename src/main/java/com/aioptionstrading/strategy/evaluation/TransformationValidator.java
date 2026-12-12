package com.aioptionstrading.strategy.evaluation;

import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.strategy.LegSide;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Plans the change from the current holdings in one underlying to a target structure, and checks
 * that no step leaves a short option uncovered or short stock open.
 *
 * <p>Buys come first, then sells that close long positions, then sells that open short positions,
 * so protection is in place before risk is added. After every step, each short call must be
 * covered by 100 shares or by a long call with a strike at or below it expiring no earlier, and
 * each short put by a long put with a strike at or above it expiring no earlier, or by cash equal
 * to its strike value. Coverage is matched greedily, which can reject an unusual but valid
 * structure; it never accepts an uncovered one.
 *
 * <p>Cash is tracked through the plan: each buy spends its price limit, and sale proceeds are not
 * counted until filled. If a buy has no price limit, cash after it is unknown, so a plan that
 * relies on cash to secure short puts is not marked safe. Contracts with a non-standard
 * deliverable (adjusted after a corporate action) are rejected because their coverage cannot be
 * verified here.
 *
 * <p>A safe plan is not approval: the target must still be evaluated and ranked as a new risk
 * decision with current prices, as if opened from scratch.
 */
public final class TransformationValidator {

    private static final int MULTIPLIER = 100;

    public record Step(OccSymbol option, LegSide side, long quantity, String purpose) {
    }

    public record Plan(List<Step> steps, boolean safe, List<String> problems) {
        public Plan {
            steps = List.copyOf(steps);
            problems = List.copyOf(problems);
        }
    }

    public Plan plan(List<Holding> current, List<Holding> target, BigDecimal cash) {
        return plan(current, target, cash, Map.of());
    }

    /**
     * @param buyPriceLimits highest price per share (for an option, per share of the deliverable,
     *     as quoted) each buy may pay; buys without one leave cash unknown afterwards
     */
    public Plan plan(List<Holding> current, List<Holding> target, BigDecimal cash,
            Map<OccSymbol, BigDecimal> buyPriceLimits) {
        Objects.requireNonNull(cash, "cash");
        // A HashMap so the share limit, under the null key, can be looked up whatever map was given.
        Map<OccSymbol, BigDecimal> limits = buyPriceLimits == null ? new HashMap<>() : new HashMap<>(buyPriceLimits);
        List<String> problems = new ArrayList<>();
        java.util.Set<String> roots = new java.util.TreeSet<>();
        for (Holding h : concat(current, target)) {
            if (h.option() != null) {
                roots.add(h.option().root());
            }
        }
        if (roots.size() > 1) {
            problems.add("Holdings span more than one underlying (" + String.join(", ", roots)
                    + "); coverage can only be checked within one");
        }
        for (Holding h : concat(current, target)) {
            if (h.option() != null && h.deliverableShares() != Holding.STANDARD_DELIVERABLE) {
                problems.add(name(h.option()) + " delivers " + h.deliverableShares()
                        + " shares per contract; adjusted contracts cannot be verified");
            }
        }
        Map<OccSymbol, Long> now = toMap(current);
        Map<OccSymbol, Long> goal = toMap(target);
        problems.addAll(coverageProblems(now, cash).stream().map(p -> "Current holdings: " + p).toList());

        List<Step> buys = new ArrayList<>();
        List<Step> closingSells = new ArrayList<>();
        List<Step> openingSells = new ArrayList<>();
        java.util.Set<OccSymbol> keys = new java.util.LinkedHashSet<>(now.keySet());
        keys.addAll(goal.keySet());
        for (OccSymbol key : keys) {
            long from = now.getOrDefault(key, 0L);
            long to = goal.getOrDefault(key, 0L);
            long delta = to - from;
            if (delta > 0) {
                buys.add(new Step(key, LegSide.BUY, delta, from < 0 ? "Buy to close" : "Buy to open"));
            } else if (delta < 0) {
                long closing = Math.min(-delta, Math.max(from, 0));
                long opening = -delta - closing;
                if (closing > 0) {
                    closingSells.add(new Step(key, LegSide.SELL, closing, "Sell to close"));
                }
                if (opening > 0) {
                    openingSells.add(new Step(key, LegSide.SELL, opening, "Sell to open"));
                }
            }
        }
        List<Step> steps = new ArrayList<>(buys);
        steps.addAll(closingSells);
        steps.addAll(openingSells);

        Map<OccSymbol, Long> state = new HashMap<>(now);
        BigDecimal remainingCash = cash;
        for (int i = 0; i < steps.size(); i++) {
            Step step = steps.get(i);
            state.merge(step.option(), step.side() == LegSide.BUY ? step.quantity() : -step.quantity(), Long::sum);
            if (step.side() == LegSide.BUY && remainingCash != null) {
                BigDecimal limit = limits.get(step.option());
                remainingCash = limit == null ? null : remainingCash.subtract(limit
                        .multiply(BigDecimal.valueOf(step.quantity()))
                        .multiply(BigDecimal.valueOf(step.option() == null ? 1 : MULTIPLIER)));
            }
            for (String p : coverageProblems(state, remainingCash)) {
                problems.add("After step " + (i + 1) + " (" + step.purpose() + " " + step.quantity() + " "
                        + name(step.option()) + "): " + p);
            }
        }
        return new Plan(steps, problems.isEmpty(), problems);
    }

    List<String> coverageProblems(Map<OccSymbol, Long> holdings, BigDecimal cash) {
        List<String> problems = new ArrayList<>();
        long shares = holdings.getOrDefault(null, 0L);
        if (shares < 0) {
            problems.add("short " + (-shares) + " shares");
            shares = 0;
        }
        List<Lot> shortCalls = lots(holdings, OptionRight.CALL, true);
        List<Lot> longCalls = lots(holdings, OptionRight.CALL, false);
        shortCalls.sort(Comparator.comparing((Lot l) -> l.symbol.strike()));
        long shareCover = shares / MULTIPLIER;
        for (Lot s : shortCalls) {
            for (long n = 0; n < s.quantity; n++) {
                Lot cover = longCalls.stream()
                        .filter(l -> l.remaining > 0 && l.symbol.strike().compareTo(s.symbol.strike()) <= 0
                                && !l.symbol.expiration().isBefore(s.symbol.expiration()))
                        .max(Comparator.comparing((Lot l) -> l.symbol.strike())
                                .thenComparing(l -> l.symbol.expiration(), Comparator.reverseOrder()))
                        .orElse(null);
                if (cover != null) {
                    cover.remaining--;
                } else if (shareCover > 0) {
                    shareCover--;
                } else {
                    problems.add("short call " + name(s.symbol) + " is uncovered");
                    break;
                }
            }
        }
        List<Lot> shortPuts = lots(holdings, OptionRight.PUT, true);
        List<Lot> longPuts = lots(holdings, OptionRight.PUT, false);
        shortPuts.sort(Comparator.comparing((Lot l) -> l.symbol.strike()).reversed());
        BigDecimal cashNeeded = BigDecimal.ZERO;
        for (Lot s : shortPuts) {
            for (long n = 0; n < s.quantity; n++) {
                Lot cover = longPuts.stream()
                        .filter(l -> l.remaining > 0 && l.symbol.strike().compareTo(s.symbol.strike()) >= 0
                                && !l.symbol.expiration().isBefore(s.symbol.expiration()))
                        .min(Comparator.comparing((Lot l) -> l.symbol.strike())
                                .thenComparing(l -> l.symbol.expiration()))
                        .orElse(null);
                if (cover != null) {
                    cover.remaining--;
                } else {
                    cashNeeded = cashNeeded.add(s.symbol.strike().multiply(BigDecimal.valueOf(MULTIPLIER)));
                }
            }
        }
        if (cash == null && cashNeeded.signum() > 0) {
            problems.add("short puts need " + cashNeeded.toPlainString()
                    + " cash to secure, and cash after an unpriced buy is unknown");
        } else if (cash != null && cashNeeded.compareTo(cash) > 0) {
            problems.add("short puts need " + cashNeeded.toPlainString() + " cash to secure, "
                    + cash.toPlainString() + " available");
        }
        return problems;
    }

    private static List<Lot> lots(Map<OccSymbol, Long> holdings, OptionRight right, boolean shortSide) {
        List<Lot> lots = new ArrayList<>();
        holdings.forEach((symbol, qty) -> {
            if (symbol != null && symbol.right() == right && qty != 0 && (qty < 0) == shortSide) {
                lots.add(new Lot(symbol, Math.abs(qty)));
            }
        });
        return lots;
    }

    private static List<Holding> concat(List<Holding> a, List<Holding> b) {
        List<Holding> all = new ArrayList<>(a);
        all.addAll(b);
        return all;
    }

    private static Map<OccSymbol, Long> toMap(List<Holding> holdings) {
        Map<OccSymbol, Long> map = new LinkedHashMap<>();
        for (Holding h : holdings) {
            map.merge(h.option(), h.quantity(), Long::sum);
        }
        map.values().removeIf(q -> q == 0);
        return map;
    }

    private static String name(OccSymbol symbol) {
        return symbol == null ? "shares" : symbol.canonical().replaceAll("\\s+", " ");
    }

    private static final class Lot {
        final OccSymbol symbol;
        final long quantity;
        long remaining;

        Lot(OccSymbol symbol, long quantity) {
            this.symbol = symbol;
            this.quantity = quantity;
            this.remaining = quantity;
        }
    }
}
