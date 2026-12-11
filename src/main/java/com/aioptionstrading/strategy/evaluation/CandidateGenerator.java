package com.aioptionstrading.strategy.evaluation;

import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.strategy.LegSide;
import com.aioptionstrading.strategy.pricing.BlackScholes;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Builds one candidate per supported strategy template from an option chain, choosing strikes by
 * delta. A template is skipped when the chain lacks the strikes or expiries it needs, or the
 * account lacks the shares or cash a covered strategy requires. Covered structures hold as many
 * shares as the chosen contract delivers. Analysis-only templates are included so they can be
 * compared; the ranker decides what is executable.
 */
public final class CandidateGenerator {

    private static final LegSide BUY = LegSide.BUY;
    private static final LegSide SELL = LegSide.SELL;

    private final GenerationPolicy policy;
    private final PricingAssumptions pricing;

    public CandidateGenerator(GenerationPolicy policy, PricingAssumptions pricing) {
        this.policy = Objects.requireNonNull(policy, "policy");
        this.pricing = Objects.requireNonNull(pricing, "pricing");
    }

    public List<Candidate> generate(ChainSnapshot chain, Holdings holdings) {
        List<Candidate> out = new ArrayList<>();
        Optional<LocalDate> primary = primaryExpiry(chain);
        if (primary.isEmpty()) {
            return out;
        }
        LocalDate exp = primary.get();
        Builder b = new Builder(chain, exp);

        b.single(out, StrategyType.LONG_CALL, OptionRight.CALL, 0.55, "Long call");
        b.single(out, StrategyType.LONG_PUT, OptionRight.PUT, -0.55, "Long put");
        b.vertical(out, StrategyType.BULL_CALL_SPREAD, OptionRight.CALL, 0.60, 0.30, true);
        b.vertical(out, StrategyType.BEAR_PUT_SPREAD, OptionRight.PUT, -0.60, -0.30, true);
        b.vertical(out, StrategyType.BULL_PUT_SPREAD, OptionRight.PUT, -0.30, -0.15, false);
        b.vertical(out, StrategyType.BEAR_CALL_SPREAD, OptionRight.CALL, 0.30, 0.15, false);
        b.ironCondor(out);
        b.butterfly(out);
        b.straddle(out, StrategyType.LONG_STRADDLE, BUY);
        b.strangle(out, StrategyType.LONG_STRANGLE, BUY);
        b.straddle(out, StrategyType.SHORT_STRADDLE, SELL);
        b.strangle(out, StrategyType.SHORT_STRANGLE, SELL);
        b.nakedCall(out);
        b.callRatioSpread(out);

        Optional<LocalDate> later = chain.expirations().stream()
                .filter(e -> chain.daysToExpiry(e) >= chain.daysToExpiry(exp) + policy.calendarGapDays())
                .findFirst();
        later.ifPresent(l -> b.calendar(out, l));
        // The long LEAPS leg must outlive the short call it covers.
        Optional<LocalDate> leaps = chain.expirations().stream()
                .filter(e -> e.isAfter(exp) && chain.daysToExpiry(e) >= policy.leapsMinDays())
                .findFirst();
        leaps.ifPresent(l -> b.leaps(out, l));

        if (holdings.shares() > 0) {
            b.covered(out, holdings);
        }
        b.cashSecuredPut(out, holdings.cash());
        return out;
    }

    Optional<LocalDate> primaryExpiry(ChainSnapshot chain) {
        return chain.expirations().stream()
                .filter(e -> {
                    long d = chain.daysToExpiry(e);
                    return d >= policy.minDays() && d <= policy.maxDays();
                })
                .min(Comparator.comparingLong(e -> Math.abs(chain.daysToExpiry(e) - policy.preferredDays())));
    }

    /** Delta of a quote, from the provider or modeled when missing. */
    double delta(OptionQuote o, BigDecimal spot) {
        if (o.delta() != null) {
            return o.delta().doubleValue();
        }
        double vol = o.impliedVolatility() != null && o.impliedVolatility().signum() > 0
                ? o.impliedVolatility().doubleValue() : pricing.fallbackVolatility();
        double years = Math.max(1, java.time.temporal.ChronoUnit.DAYS.between(pricing.valuationDate(),
                o.expiration())) / 365.0;
        return BlackScholes.greeks(o.right(), spot.doubleValue(), o.strike().doubleValue(), years,
                pricing.riskFreeRate(), pricing.dividendYield(), vol).delta();
    }

    private final class Builder {
        private final ChainSnapshot chain;
        private final LocalDate exp;
        private final BigDecimal spot;

        Builder(ChainSnapshot chain, LocalDate exp) {
            this.chain = chain;
            this.exp = exp;
            this.spot = chain.underlyingPrice();
        }

        Optional<OptionQuote> byDelta(LocalDate expiry, OptionRight right, double target) {
            return chain.options(expiry, right).stream()
                    .filter(o -> o.bid().signum() > 0 || o.ask().signum() > 0)
                    .min(Comparator.comparingDouble(o -> Math.abs(delta(o, spot) - target)));
        }

        Optional<OptionQuote> atm(LocalDate expiry, OptionRight right) {
            return chain.options(expiry, right).stream()
                    .min(Comparator.comparing(o -> o.strike().subtract(spot).abs()));
        }

        void add(List<Candidate> out, StrategyType type, String description, Leg... legs) {
            out.add(new Candidate(type, chain.underlying(), List.of(legs), description));
        }

        void single(List<Candidate> out, StrategyType type, OptionRight right, double delta, String name) {
            byDelta(exp, right, delta).ifPresent(o -> add(out, type, name + " " + label(o), Leg.option(o, BUY, 1)));
        }

        void vertical(List<Candidate> out, StrategyType type, OptionRight right, double nearDelta, double farDelta,
                boolean debit) {
            Optional<OptionQuote> near = byDelta(exp, right, nearDelta);
            Optional<OptionQuote> far = byDelta(exp, right, farDelta);
            if (near.isEmpty() || far.isEmpty() || near.get().strike().compareTo(far.get().strike()) == 0) {
                return;
            }
            LegSide nearSide = debit ? BUY : SELL;
            LegSide farSide = debit ? SELL : BUY;
            add(out, type, type.name() + " " + label(near.get()) + "/" + label(far.get()),
                    Leg.option(near.get(), nearSide, 1), Leg.option(far.get(), farSide, 1));
        }

        void ironCondor(List<Candidate> out) {
            Optional<OptionQuote> sp = byDelta(exp, OptionRight.PUT, -0.20);
            Optional<OptionQuote> lp = byDelta(exp, OptionRight.PUT, -0.10);
            Optional<OptionQuote> sc = byDelta(exp, OptionRight.CALL, 0.20);
            Optional<OptionQuote> lc = byDelta(exp, OptionRight.CALL, 0.10);
            if (sp.isEmpty() || lp.isEmpty() || sc.isEmpty() || lc.isEmpty()) {
                return;
            }
            if (lp.get().strike().compareTo(sp.get().strike()) >= 0
                    || sp.get().strike().compareTo(sc.get().strike()) >= 0
                    || sc.get().strike().compareTo(lc.get().strike()) >= 0) {
                return;
            }
            add(out, StrategyType.IRON_CONDOR, "Iron condor " + label(lp.get()) + "/" + label(sp.get()) + "/"
                    + label(sc.get()) + "/" + label(lc.get()),
                    Leg.option(lp.get(), BUY, 1), Leg.option(sp.get(), SELL, 1),
                    Leg.option(sc.get(), SELL, 1), Leg.option(lc.get(), BUY, 1));
        }

        void butterfly(List<Candidate> out) {
            Optional<OptionQuote> center = atm(exp, OptionRight.CALL);
            Optional<OptionQuote> lower = byDelta(exp, OptionRight.CALL, 0.75);
            if (center.isEmpty() || lower.isEmpty()) {
                return;
            }
            BigDecimal width = center.get().strike().subtract(lower.get().strike());
            if (width.signum() <= 0) {
                return;
            }
            chain.find(exp, OptionRight.CALL, center.get().strike().add(width)).ifPresent(upper -> add(out,
                    StrategyType.LONG_CALL_BUTTERFLY, "Call butterfly " + label(lower.get()) + "/"
                            + label(center.get()) + "/" + label(upper),
                    Leg.option(lower.get(), BUY, 1), Leg.option(center.get(), SELL, 2), Leg.option(upper, BUY, 1)));
        }

        void straddle(List<Candidate> out, StrategyType type, LegSide side) {
            Optional<OptionQuote> call = atm(exp, OptionRight.CALL);
            if (call.isEmpty()) {
                return;
            }
            chain.find(exp, OptionRight.PUT, call.get().strike()).ifPresent(put -> add(out, type,
                    type.name() + " " + label(call.get()), Leg.option(call.get(), side, 1), Leg.option(put, side, 1)));
        }

        void strangle(List<Candidate> out, StrategyType type, LegSide side) {
            Optional<OptionQuote> call = byDelta(exp, OptionRight.CALL, 0.30);
            Optional<OptionQuote> put = byDelta(exp, OptionRight.PUT, -0.30);
            if (call.isEmpty() || put.isEmpty() || put.get().strike().compareTo(call.get().strike()) >= 0) {
                return;
            }
            add(out, type, type.name() + " " + label(put.get()) + "/" + label(call.get()),
                    Leg.option(call.get(), side, 1), Leg.option(put.get(), side, 1));
        }

        void calendar(List<Candidate> out, LocalDate later) {
            atm(exp, OptionRight.CALL).ifPresent(nearCall -> chain.find(later, OptionRight.CALL, nearCall.strike())
                    .ifPresent(farCall -> add(out, StrategyType.CALL_CALENDAR,
                            "Call calendar " + label(nearCall) + "/" + label(farCall),
                            Leg.option(nearCall, SELL, 1), Leg.option(farCall, BUY, 1))));
            Optional<OptionQuote> shortCall = byDelta(exp, OptionRight.CALL, 0.30);
            Optional<OptionQuote> longCall = byDelta(later, OptionRight.CALL, 0.60);
            if (shortCall.isPresent() && longCall.isPresent()
                    && longCall.get().strike().compareTo(shortCall.get().strike()) < 0) {
                add(out, StrategyType.CALL_DIAGONAL, "Call diagonal " + label(longCall.get()) + "/"
                        + label(shortCall.get()),
                        Leg.option(longCall.get(), BUY, 1), Leg.option(shortCall.get(), SELL, 1));
            }
        }

        void leaps(List<Candidate> out, LocalDate leapsExpiry) {
            Optional<OptionQuote> deep = byDelta(leapsExpiry, OptionRight.CALL, 0.75);
            if (deep.isEmpty()) {
                return;
            }
            add(out, StrategyType.LEAPS_CALL, "LEAPS call " + label(deep.get()), Leg.option(deep.get(), BUY, 1));
            byDelta(exp, OptionRight.CALL, 0.30)
                    .filter(s -> s.strike().compareTo(deep.get().strike()) > 0)
                    .ifPresent(s -> add(out, StrategyType.POOR_MANS_COVERED_CALL,
                            "Poor man's covered call " + label(deep.get()) + "/" + label(s),
                            Leg.option(deep.get(), BUY, 1), Leg.option(s, SELL, 1)));
        }

        /** A naked call: short volatility with unbounded loss, for analysis only. */
        void nakedCall(List<Candidate> out) {
            byDelta(exp, OptionRight.CALL, 0.20).ifPresent(c -> add(out, StrategyType.NAKED_CALL,
                    "Naked call " + label(c), Leg.option(c, SELL, 1)));
        }

        /** A 1x2 call ratio spread: one call bought near the money, two sold further out. */
        void callRatioSpread(List<Candidate> out) {
            Optional<OptionQuote> bought = byDelta(exp, OptionRight.CALL, 0.50);
            Optional<OptionQuote> sold = byDelta(exp, OptionRight.CALL, 0.25);
            if (bought.isEmpty() || sold.isEmpty() || sold.get().strike().compareTo(bought.get().strike()) <= 0) {
                return;
            }
            add(out, StrategyType.CALL_RATIO_SPREAD, "Call ratio spread " + label(bought.get()) + "/"
                    + label(sold.get()) + " x2", Leg.option(bought.get(), BUY, 1), Leg.option(sold.get(), SELL, 2));
        }

        /**
         * Covered calls and collars sell a call, so they need shares no other call covers; a
         * protective put can use any held shares. Each holds the shares its contract delivers.
         */
        void covered(List<Candidate> out, Holdings holdings) {
            Optional<OptionQuote> call = byDelta(exp, OptionRight.CALL, 0.30);
            Optional<OptionQuote> put = byDelta(exp, OptionRight.PUT, -0.30);
            call.filter(c -> holdings.sharesFreeForCalls() >= c.multiplier()).ifPresent(c -> out.add(new Candidate(
                    StrategyType.COVERED_CALL, chain.underlying(), List.of(sharesFor(c), Leg.option(c, SELL, 1)),
                    "Covered call " + label(c), true)));
            put.filter(p -> holdings.shares() >= p.multiplier()).ifPresent(p -> out.add(new Candidate(
                    StrategyType.PROTECTIVE_PUT, chain.underlying(), List.of(sharesFor(p), Leg.option(p, BUY, 1)),
                    "Protective put " + label(p), true)));
            Optional<OptionQuote> collarPut = byDelta(exp, OptionRight.PUT, -0.25);
            Optional<OptionQuote> collarCall = byDelta(exp, OptionRight.CALL, 0.25);
            if (collarPut.isPresent() && collarCall.isPresent()
                    && collarPut.get().multiplier() == collarCall.get().multiplier()
                    && holdings.sharesFreeForCalls() >= collarCall.get().multiplier()
                    && collarPut.get().strike().compareTo(collarCall.get().strike()) < 0) {
                out.add(new Candidate(StrategyType.COLLAR, chain.underlying(),
                        List.of(sharesFor(collarCall.get()), Leg.option(collarPut.get(), BUY, 1),
                                Leg.option(collarCall.get(), SELL, 1)),
                        "Collar " + label(collarPut.get()) + "/" + label(collarCall.get()), true));
            }
        }

        private Leg sharesFor(OptionQuote contract) {
            return Leg.stock(BUY, contract.multiplier(), spot);
        }

        void cashSecuredPut(List<Candidate> out, BigDecimal cash) {
            byDelta(exp, OptionRight.PUT, -0.30).ifPresent(p -> {
                BigDecimal collateral = p.strike().multiply(BigDecimal.valueOf(p.multiplier()));
                if (cash.compareTo(collateral) >= 0) {
                    add(out, StrategyType.CASH_SECURED_PUT, "Cash-secured put " + label(p), Leg.option(p, SELL, 1));
                }
            });
        }

        private String label(OptionQuote o) {
            return o.strike().toPlainString() + (o.right() == OptionRight.CALL ? "C " : "P ") + o.expiration();
        }
    }
}
