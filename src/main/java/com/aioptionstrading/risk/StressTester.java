package com.aioptionstrading.risk;

import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.strategy.evaluation.Leg;
import com.aioptionstrading.strategy.evaluation.OptionQuote;
import com.aioptionstrading.strategy.evaluation.PricingAssumptions;
import com.aioptionstrading.strategy.pricing.BlackScholes;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Revalues a position under price gaps and volatility shocks the next day, and at the first
 * expiration, and measures the cash an assignment of its short options would demand.
 */
public final class StressTester {

    public record Scenario(String name, double priceShock, double volShock, boolean atExpiration) {
    }

    public record ScenarioResult(Scenario scenario, BigDecimal pnl) {
    }

    /**
     * @param worstLoss largest loss across scenarios, as a positive number (zero if none lose)
     * @param assignmentCash cash needed if every in-the-money short put were assigned at its strike
     *     after the worst downside gap, less long puts that could be exercised against them
     */
    public record StressResult(BigDecimal worstLoss, Scenario worstScenario, List<ScenarioResult> results,
            BigDecimal assignmentCash) {
    }

    private static final double[] PRICE_SHOCKS = {-0.30, -0.20, -0.10, -0.05, 0.0, 0.05, 0.10, 0.20, 0.30};
    private static final double[] VOL_SHOCKS = {-0.30, 0.0, 0.50};

    private final PricingAssumptions pricing;

    public StressTester(PricingAssumptions pricing) {
        this.pricing = Objects.requireNonNull(pricing, "pricing");
    }

    public static List<Scenario> standardScenarios() {
        List<Scenario> scenarios = new ArrayList<>();
        for (double p : PRICE_SHOCKS) {
            for (double v : VOL_SHOCKS) {
                scenarios.add(new Scenario(String.format("Gap %+.0f%%, volatility %+.0f%%", p * 100, v * 100), p, v,
                        false));
            }
            scenarios.add(new Scenario(String.format("Expiration at %+.0f%%", p * 100), p, 0, true));
        }
        return scenarios;
    }

    public StressResult test(List<Leg> legs, BigDecimal underlyingPrice) {
        double spot = underlyingPrice.doubleValue();
        LocalDate nextDay = pricing.valuationDate().plusDays(1);
        LocalDate expiry = legs.stream().filter(l -> !l.isStock()).map(l -> l.option().expiration())
                .min(Comparator.naturalOrder()).orElse(nextDay);
        List<ScenarioResult> results = new ArrayList<>();
        for (Scenario s : standardScenarios()) {
            LocalDate date = s.atExpiration() ? expiry : nextDay;
            double price = spot * (1 + s.priceShock());
            double pnl = 0;
            for (Leg leg : legs) {
                double value = value(leg, price, date, s.volShock());
                pnl += (value - leg.entryPrice().doubleValue()) * leg.signedUnits();
            }
            results.add(new ScenarioResult(s, round(pnl)));
        }
        ScenarioResult worst = results.stream().min(Comparator.comparing(ScenarioResult::pnl)).orElseThrow();
        BigDecimal worstLoss = worst.pnl().signum() < 0 ? worst.pnl().negate() : BigDecimal.ZERO;
        return new StressResult(worstLoss, worst.scenario(), results,
                assignmentCash(legs, spot * (1 + PRICE_SHOCKS[0])));
    }

    private double value(Leg leg, double price, LocalDate date, double volShock) {
        if (leg.isStock()) {
            return price;
        }
        OptionQuote o = leg.option();
        double years = Math.max(0, ChronoUnit.DAYS.between(date, o.expiration())) / 365.0;
        double iv = o.impliedVolatility() != null && o.impliedVolatility().signum() > 0
                ? o.impliedVolatility().doubleValue() : pricing.fallbackVolatility();
        double vol = Math.max(0.01, iv * (1 + volShock));
        return BlackScholes.price(o.right(), price, o.strike().doubleValue(), years, pricing.riskFreeRate(),
                pricing.dividendYield(), vol);
    }

    private static BigDecimal assignmentCash(List<Leg> legs, double price) {
        double cash = 0;
        for (Leg leg : legs) {
            if (leg.isStock() || leg.option().right() != OptionRight.PUT) {
                continue;
            }
            double strike = leg.option().strike().doubleValue();
            if (strike > price) {
                // A short put assigned buys shares at the strike; a long put sells them at its strike.
                cash -= leg.signedUnits() * strike;
            }
        }
        return round(Math.max(0, cash));
    }

    private static BigDecimal round(double v) {
        return BigDecimal.valueOf(v).setScale(4, RoundingMode.HALF_EVEN);
    }
}
