package com.aioptionstrading.strategy.evaluation;

import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.strategy.pricing.BlackScholes;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;

/**
 * Computes the P&amp;L of a set of legs at the evaluation date, which is the earliest option expiry.
 *
 * <p>When every option leg expires on that date the payoff is piecewise linear in the underlying
 * price, and break-evens, maximum profit and maximum loss are computed exactly in decimal
 * arithmetic from the strikes. When some legs expire later (calendars, diagonals, poor man's
 * covered calls) those legs are valued with Black-Scholes at their implied volatility and the
 * profile is searched on a fine price grid; such profiles are flagged {@code modeled}.
 *
 * <p>Whether profit or loss is unbounded is decided exactly from the net number of long calls and
 * shares, which sets the slope of P&amp;L as the price rises without limit.
 */
public final class PayoffCalculator {

    private static final int SCALE = 4;
    private static final int GRID_POINTS = 4000;

    private final PricingAssumptions pricing;

    public PayoffCalculator(PricingAssumptions pricing) {
        this.pricing = Objects.requireNonNull(pricing, "pricing");
    }

    public static LocalDate evaluationDate(List<Leg> legs, LocalDate fallback) {
        return legs.stream()
                .filter(l -> !l.isStock())
                .map(l -> l.option().expiration())
                .min(Comparator.naturalOrder())
                .orElse(fallback);
    }

    /** Cash paid to open one unit (negative for a credit). */
    public static BigDecimal netDebit(List<Leg> legs) {
        return legs.stream().map(Leg::openingCashOutlay).reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(SCALE, RoundingMode.HALF_EVEN);
    }

    /** P&amp;L of one unit at the evaluation date if the underlying is at {@code price}. */
    public BigDecimal pnlAt(List<Leg> legs, BigDecimal price) {
        LocalDate evaluationDate = evaluationDate(legs, pricing.valuationDate());
        BigDecimal total = BigDecimal.ZERO;
        for (Leg leg : legs) {
            BigDecimal value = legValue(leg, price, evaluationDate);
            total = total.add(value.subtract(leg.entryPrice()).multiply(BigDecimal.valueOf(leg.signedUnits())));
        }
        return total.setScale(SCALE, RoundingMode.HALF_EVEN);
    }

    double pnlAt(List<Leg> legs, double price, LocalDate evaluationDate) {
        double total = 0;
        for (Leg leg : legs) {
            double value = legValue(leg, price, evaluationDate);
            total += (value - leg.entryPrice().doubleValue()) * leg.signedUnits();
        }
        return total;
    }

    public PayoffProfile analyze(List<Leg> legs) {
        if (legs.isEmpty()) {
            throw new IllegalArgumentException("A strategy needs at least one leg");
        }
        LocalDate evaluationDate = evaluationDate(legs, pricing.valuationDate());
        boolean modeled = legs.stream()
                .anyMatch(l -> !l.isStock() && l.option().expiration().isAfter(evaluationDate));
        long slope = upsideSlope(legs);
        return modeled ? analyzeModeled(legs, evaluationDate, slope) : analyzeExact(legs, evaluationDate, slope);
    }

    /** Net long calls and shares (times multipliers): the P&amp;L slope as price goes to infinity. */
    static long upsideSlope(List<Leg> legs) {
        long slope = 0;
        for (Leg leg : legs) {
            if (leg.isStock() || leg.option().right() == OptionRight.CALL) {
                slope += leg.signedUnits();
            }
        }
        return slope;
    }

    private PayoffProfile analyzeExact(List<Leg> legs, LocalDate evaluationDate, long slope) {
        TreeSet<BigDecimal> pointSet = new TreeSet<>();
        pointSet.add(BigDecimal.ZERO);
        legs.stream().filter(l -> !l.isStock()).forEach(l -> pointSet.add(l.option().strike()));
        List<BigDecimal> points = new ArrayList<>(pointSet);
        List<BigDecimal> values = points.stream().map(p -> pnlAt(legs, p)).toList();

        BigDecimal max = values.stream().max(Comparator.naturalOrder()).orElseThrow();
        BigDecimal min = values.stream().min(Comparator.naturalOrder()).orElseThrow();
        BigDecimal maxProfit = slope > 0 ? null : max;
        BigDecimal maxLoss = slope < 0 ? null : min.signum() < 0 ? min.negate() : BigDecimal.ZERO.setScale(SCALE);

        List<BigDecimal> breakEvens = new ArrayList<>();
        for (int i = 0; i < points.size(); i++) {
            BigDecimal v = values.get(i);
            if (v.signum() == 0 && points.get(i).signum() > 0) {
                addDistinct(breakEvens, points.get(i));
            }
            if (i + 1 < points.size()) {
                BigDecimal next = values.get(i + 1);
                if (v.signum() * next.signum() < 0) {
                    BigDecimal width = points.get(i + 1).subtract(points.get(i));
                    BigDecimal root = points.get(i).add(v.negate().multiply(width)
                            .divide(next.subtract(v), SCALE, RoundingMode.HALF_EVEN));
                    addDistinct(breakEvens, root);
                }
            }
        }
        BigDecimal lastPoint = points.get(points.size() - 1);
        BigDecimal lastValue = values.get(values.size() - 1);
        if (slope != 0 && lastValue.signum() != 0 && lastValue.signum() != Long.signum(slope)) {
            addDistinct(breakEvens, lastPoint.subtract(lastValue.divide(BigDecimal.valueOf(slope), SCALE,
                    RoundingMode.HALF_EVEN)));
        }
        breakEvens.sort(Comparator.naturalOrder());
        return new PayoffProfile(evaluationDate, netDebit(legs), maxProfit, maxLoss, breakEvens, false);
    }

    /**
     * P&amp;L slope as price rises without limit when later legs are valued with Black-Scholes: a
     * call that has not expired gains only {@code exp(-q * remaining)} per dollar, so with a
     * dividend yield an equal-size calendar or diagonal loses without limit on the upside.
     */
    double modeledUpsideSlope(List<Leg> legs, LocalDate evaluationDate) {
        double slope = 0;
        for (Leg leg : legs) {
            if (leg.isStock()) {
                slope += leg.signedUnits();
            } else if (leg.option().right() == OptionRight.CALL) {
                double remaining = Math.max(0, ChronoUnit.DAYS.between(evaluationDate, leg.option().expiration()))
                        / 365.0;
                slope += leg.signedUnits() * Math.exp(-pricing.dividendYield() * remaining);
            }
        }
        return slope;
    }

    private PayoffProfile analyzeModeled(List<Leg> legs, LocalDate evaluationDate, long integerSlope) {
        double modeledSlope = modeledUpsideSlope(legs, evaluationDate);
        int slope = Math.abs(modeledSlope) < 1e-9 ? 0 : (modeledSlope > 0 ? 1 : -1);
        double highestStrike = legs.stream().filter(l -> !l.isStock())
                .mapToDouble(l -> l.option().strike().doubleValue()).max().orElse(1);
        double lo = 0.0001;
        double hi = highestStrike * 4;
        double step = (hi - lo) / GRID_POINTS;
        double max = Double.NEGATIVE_INFINITY;
        double min = Double.POSITIVE_INFINITY;
        List<BigDecimal> breakEvens = new ArrayList<>();
        double prevPrice = lo;
        double prev = pnlAt(legs, lo, evaluationDate);
        for (int i = 0; i <= GRID_POINTS; i++) {
            double price = lo + i * step;
            double value = pnlAt(legs, price, evaluationDate);
            max = Math.max(max, value);
            min = Math.min(min, value);
            if (i > 0 && Math.signum(prev) * Math.signum(value) < 0) {
                double root = bisect(legs, evaluationDate, prevPrice, price);
                breakEvens.add(decimal(root));
            }
            prev = value;
            prevPrice = price;
        }
        BigDecimal maxProfit = slope > 0 ? null : decimal(max);
        BigDecimal maxLoss = slope < 0 ? null : decimal(Math.max(0, -min));
        return new PayoffProfile(evaluationDate, netDebit(legs), maxProfit, maxLoss, breakEvens, true);
    }

    private double bisect(List<Leg> legs, LocalDate evaluationDate, double a, double b) {
        double fa = pnlAt(legs, a, evaluationDate);
        for (int i = 0; i < 60; i++) {
            double m = (a + b) / 2;
            double fm = pnlAt(legs, m, evaluationDate);
            if (Math.signum(fm) == Math.signum(fa)) {
                a = m;
                fa = fm;
            } else {
                b = m;
            }
        }
        return (a + b) / 2;
    }

    private BigDecimal legValue(Leg leg, BigDecimal price, LocalDate evaluationDate) {
        if (leg.isStock()) {
            return price;
        }
        OptionQuote o = leg.option();
        if (!o.expiration().isAfter(evaluationDate)) {
            return intrinsic(o.right(), o.strike(), price);
        }
        return decimal(legValue(leg, price.doubleValue(), evaluationDate));
    }

    double legValue(Leg leg, double price, LocalDate evaluationDate) {
        if (leg.isStock()) {
            return price;
        }
        OptionQuote o = leg.option();
        double strike = o.strike().doubleValue();
        if (!o.expiration().isAfter(evaluationDate)) {
            return o.right() == OptionRight.CALL ? Math.max(0, price - strike) : Math.max(0, strike - price);
        }
        if (price <= 0) {
            return o.right() == OptionRight.CALL ? 0 : strike;
        }
        double years = ChronoUnit.DAYS.between(evaluationDate, o.expiration()) / 365.0;
        return BlackScholes.price(o.right(), price, strike, years, pricing.riskFreeRate(), pricing.dividendYield(),
                volatility(o));
    }

    double volatility(OptionQuote o) {
        return o.impliedVolatility() != null && o.impliedVolatility().signum() > 0
                ? o.impliedVolatility().doubleValue()
                : pricing.fallbackVolatility();
    }

    static BigDecimal intrinsic(OptionRight right, BigDecimal strike, BigDecimal price) {
        BigDecimal v = right == OptionRight.CALL ? price.subtract(strike) : strike.subtract(price);
        return v.signum() > 0 ? v : BigDecimal.ZERO;
    }

    private static void addDistinct(List<BigDecimal> list, BigDecimal value) {
        if (list.stream().noneMatch(v -> v.compareTo(value) == 0)) {
            list.add(value);
        }
    }

    private static BigDecimal decimal(double value) {
        return BigDecimal.valueOf(value).setScale(SCALE, RoundingMode.HALF_EVEN);
    }
}
